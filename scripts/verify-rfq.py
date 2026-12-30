"""RFQ API regression against disposable Docker Compose PostgreSQL fixtures."""
import datetime as dt
import json
import subprocess
import urllib.request
import urllib.error
import uuid
from decimal import Decimal

def sql(statement):
    return subprocess.check_output(["docker","compose","exec","-T","db","psql","-U","procureagent","-d","procureagent","-At","-v","ON_ERROR_STOP=1","-c",statement], text=True).strip()

def call(method, path, token=None, body=None, expected=200):
    headers = {"Content-Type":"application/json"}
    if token: headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request("http://localhost:8080"+path, data=None if body is None else json.dumps(body).encode(), headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=15) as res:
            status, data = res.status, res.read()
    except urllib.error.HTTPError as res:
        status, data = res.code, res.read()
    assert status == expected, (method,path,expected,status,data)
    return json.loads(data) if data else None

def register():
    email = str(uuid.uuid4())+"@example.test"
    user = call("POST","/api/auth/register",body=dict(email=email,password="LocalTestOnly!2026",organizationName="RFQ test",baseCurrency="USD",timezone="UTC"),expected=201)
    return user, sql("SELECT id FROM app_users WHERE email='"+email+"'")

owner, actor = register()
a, aid = register()
b, bid = register()
outsider, oid = register()
org = owner["organizationId"]
root = "/api/organizations/"+org+"/rfqs"
def uid(): return str(uuid.uuid4())
def supplier(user):
    sid = uid()
    sql(f"""INSERT INTO suppliers(id,organization_id,legal_name,contact_email,category,country_code,status)
    VALUES ('{sid}','{org}','{sid}','test@example.test','Office','US','ACTIVE');
    INSERT INTO supplier_documents(id,organization_id,supplier_id,document_type,filename,content_type,content_sha256,content,expires_on,reviewed_at)
    VALUES ('{uid()}','{org}','{sid}','REGISTRATION','fixture.pdf','application/pdf',repeat('0',64),decode('00','hex'),current_date+90,now());
    INSERT INTO memberships(organization_id,user_id,role) VALUES ('{org}','{user}','SUPPLIER');
    INSERT INTO supplier_accounts(organization_id,supplier_id,user_id) VALUES ('{org}','{sid}','{user}');""")
    return sid
sa,sb = supplier(aid),supplier(bid)
def requisition():
    rid=uid()
    sql(f"""INSERT INTO requisitions(id,organization_id,reference,requester_id,justification,currency,status)
    VALUES ('{rid}','{org}','{rid}','{actor}','Test','USD','SOURCING');
    INSERT INTO requisition_lines(id,organization_id,requisition_id,description,quantity,unit,estimated_unit_cost)
    VALUES ('{uid()}','{org}','{rid}','Monitor',2,'each',100);""")
    return rid
today=dt.datetime.now(dt.timezone.utc)
def create(partial=False):
    return dict(requisitionId=requisition(),submissionDeadline=(today+dt.timedelta(days=3)).isoformat(),allowPartial=partial,commercialTerms="Net 30",supplierIds=[sa,sb])
def post(path,token,body=None,expected=200): return call("POST",path,token,body,expected)
def get(path,token,expected=200): return call("GET",path,token,expected=expected)
o,at,bt,ot=[u["token"] for u in (owner,a,b,outsider)]
body=create()
post(root,ot,body,403)
post(root,o,dict(body,supplierIds=[sa,sa]),400)
rfq=post(root,o,body,201)
assert rfq["status"]=="DRAFT" and len(rfq["lines"])==1
path=root+"/"+rfq["id"]
get(path,ot,403)
sql(f"UPDATE suppliers SET status='SUSPENDED' WHERE id='{sb}'")
post(path+"/publish",o,expected=409)
sql(f"UPDATE suppliers SET status='ACTIVE' WHERE id='{sb}'")
assert post(path+"/publish",o)["status"]=="OPEN"
post(path+"/publish",o,expected=409)
assert get(path,at)["id"]==rfq["id"]
line=dict(rfqLineId=rfq["lines"][0]["id"],quantity=2,unitPrice=100,discountRate=0.1,taxRate=0.1,taxInclusive=False)
quote=dict(validUntil=(today+dt.timedelta(days=10)).date().isoformat(),deliveryDays=5,paymentTerms="Net 30",lines=[line])
qp=path+"/quotations"
post(qp,ot,quote,403)
post(qp,o,quote,403)
post(qp,at,dict(quote,validUntil=today.date().isoformat()),400)
post(qp,at,dict(quote,lines=[line,line]),400)
post(qp,at,dict(quote,lines=[dict(line,quantity=1)]),400)
post(qp,at,dict(quote,lines=[dict(line,quantity=3)]),400)
post(qp,at,dict(quote,lines=[dict(line,rfqLineId=uid())]),400)
q=post(qp,at,quote,201)
assert q["version"]==1 and Decimal(str(q["total"]))==Decimal("198")
get(qp+"/"+q["id"],bt,403)
get(qp,at,403)
get(qp+"/"+q["id"],ot,403)
q2=post(qp,at,dict(quote,lines=[dict(line,unitPrice=120)]),201)
assert q2["id"]==q["id"] and q2["version"]==2
assert sql(f"SELECT total FROM quotation_versions WHERE quotation_id='{q['id']}' AND version=1")=="198.0000"
get(qp,o,403)
get(qp+"/"+q["id"],o,403)
post(path+"/close",o,expected=409)
post(path+"/evaluation",o,expected=409)
sql(f"UPDATE suppliers SET status='SUSPENDED' WHERE id='{sa}'")
post(qp,at,quote,409)
sql(f"UPDATE suppliers SET status='ACTIVE' WHERE id='{sa}'")
sql(f"UPDATE rfqs SET submission_deadline=now()-interval '1 second' WHERE id='{rfq['id']}'")
post(qp,at,quote,409)
assert get(qp+"/"+q["id"],at)["version"]==2
post(path+"/close",at,expected=403)
post(path+"/close",o,expected=204)
assert len(get(qp,o))==1
post(path+"/close",o,expected=409)
post(path+"/evaluation",o,expected=204)
assert get(path+"/evaluation",o)[0]["complete"]
get(path+"/evaluation",at,403)
award=dict(quotationId=q["id"],version=2,rationale="Best compliant full quantity offer")
post(path+"/award",o,dict(award,version=1),409)
post(path+"/award",o,dict(award,rationale=""),400)
post(path+"/award",at,award,403)
post(path+"/award",o,award,201)
post(path+"/award",o,award,409)
assert get(path,o)["status"]=="AWARDED"
assert sql(f"SELECT status FROM requisitions WHERE id='{body['requisitionId']}'")=="PENDING_APPROVAL"
assert sql(f"SELECT count(*) FROM rfq_awards WHERE rfq_id='{rfq['id']}'")=="1"
partial=post(root,o,create(True),201)
pp=root+"/"+partial["id"]
post(pp+"/publish",o)
pq=post(pp+"/quotations",bt,dict(quote,lines=[dict(line,rfqLineId=partial["lines"][0]["id"],quantity=1)]),201)
assert Decimal(str(pq["total"]))==Decimal("99")
assert sql(f"SELECT count(*) FROM outbox_events WHERE aggregate_id='{rfq['id']}' AND event_type='RFQPublished'")=="1"
print("RFQ integration passed: permissions, eligibility, publication, deadlines, coverage, totals, versions, confidentiality, partial quantities and outbox")

# Budget integration uses the awarded requisition above.
rid=body["requisitionId"]
budget=uid()
small=uid()
sql(f"""UPDATE requisitions SET cost_center='QA' WHERE id='{rid}';
INSERT INTO budgets(id,organization_id,cost_center,fiscal_period,currency,allocated)
VALUES ('{budget}','{org}','QA','2027','USD',1000),
('{small}','{org}','QA','2026','USD',100);""")
bp=f"/api/organizations/{org}/requisitions/{rid}/budget"
def budget_call(action,token,key,payload=None,expected=200):
    headers={"Content-Type":"application/json","Authorization":"Bearer "+token,"Idempotency-Key":key}
    request=urllib.request.Request("http://localhost:8080"+bp+"/"+action,
        data=json.dumps(payload).encode() if payload is not None else None,headers=headers,method="POST")
    try:
        with urllib.request.urlopen(request,timeout=15) as res:
            status,data=res.status,res.read()
    except urllib.error.HTTPError as res:
        status,data=res.code,res.read()
    assert status==expected,(action,status,expected,data)
    return json.loads(data) if data else None
budget_call("reserve",ot,uid(),dict(budgetId=budget),403)
budget_call("reserve",o,uid(),dict(budgetId=small),409)
from concurrent.futures import ThreadPoolExecutor
key=uid()
with ThreadPoolExecutor(max_workers=2) as pool:
    results=list(pool.map(lambda _:budget_call("reserve",o,key,dict(budgetId=budget)),range(2)))
assert results[0]==results[1]
assert Decimal(str(results[0]["amount"]))==Decimal("237.6")
assert sql(f"SELECT reservations FROM budgets WHERE id='{budget}'")=="237.6000"
budget_call("reserve",o,key,dict(budgetId=small),409)
budget_call("reserve",o,uid(),dict(budgetId=budget),409)
budget_call("release",o,uid(),expected=409)
sql(f"UPDATE requisitions SET status='REJECTED' WHERE id='{rid}'")
release_key=uid()
budget_call("release",o,release_key)
budget_call("release",o,release_key)
budget_call("release",o,uid(),expected=409)
assert sql(f"SELECT reservations FROM budgets WHERE id='{budget}'")=="0.0000"
assert sql(f"SELECT count(*) FROM budget_movements WHERE requisition_id='{rid}'")=="2"
print("Budget reservation and release integration passed")

# Two distinct awarded requisitions competing for a single insufficient budget.
def awarded_fixture():
    rbody=create()
    r=post(root,o,rbody,201)
    p=root+"/"+r["id"]
    post(p+"/publish",o)
    q=post(p+"/quotations",at,dict(quote,lines=[dict(line,rfqLineId=r["lines"][0]["id"])]),201)
    sql(f"UPDATE rfqs SET submission_deadline=now()-interval '1 second' WHERE id='{r['id']}'")
    post(p+"/close",o,expected=204)
    post(p+"/evaluation",o,expected=204)
    post(p+"/award",o,dict(quotationId=q["id"],version=q["version"],rationale="Complete compliant supplier offer"),201)
    rid=rbody["requisitionId"]
    sql(f"UPDATE requisitions SET cost_center='RACE' WHERE id='{rid}'")
    return rid
race_budget=uid()
sql(f"INSERT INTO budgets(id,organization_id,cost_center,fiscal_period,currency,allocated) VALUES ('{race_budget}','{org}','RACE','2027','USD',300)")
race_reqs=[awarded_fixture(),awarded_fixture()]
def race_reserve(rid):
    request=urllib.request.Request(f"http://localhost:8080/api/organizations/{org}/requisitions/{rid}/budget/reserve",
        data=json.dumps(dict(budgetId=race_budget)).encode(),headers={"Content-Type":"application/json","Authorization":"Bearer "+o,"Idempotency-Key":uid()},method="POST")
    try:
        with urllib.request.urlopen(request,timeout=30) as res: return res.status
    except urllib.error.HTTPError as res: return res.code
with ThreadPoolExecutor(max_workers=2) as pool:
    statuses=list(pool.map(race_reserve,race_reqs))
assert sorted(statuses)==[200,409],statuses
assert sql(f"SELECT reservations FROM budgets WHERE id='{race_budget}'")=="198.0000"
assert sql(f"SELECT count(*) FROM budget_movements WHERE budget_id='{race_budget}'")=="1"
print("Concurrent overspending prevention passed")

# Approval controls using actual awarded requisitions and reservations.
ap=f"/api/organizations/{org}/approvals"
approver, approver_id=register()
finance, finance_id=register()
manager, manager_id=register()
for user,role in [(approver_id,"APPROVER"),(finance_id,"FINANCE_OFFICER"),(manager_id,"PROCUREMENT_MANAGER"),(actor,"APPROVER"),(approver_id,"FINANCE_OFFICER")]:
    sql(f"INSERT INTO memberships(organization_id,user_id,role) VALUES ('{org}','{user}','{role}')")
apt,ft,mt=[x["token"] for x in (approver,finance,manager)]
policy=dict(currency="USD",financeThreshold=198)
post(ap+"/policy",ot,policy,403)
post(ap+"/policy",o,policy,204)
approval_budget=uid()
sql(f"INSERT INTO budgets(id,organization_id,cost_center,fiscal_period,currency,allocated) VALUES ('{approval_budget}','{org}','RACE','2028','USD',2000)")
def approval_fixture():
    rid=awarded_fixture()
    post(ap,mt,dict(requisitionId=rid),409)
    request=urllib.request.Request(f"http://localhost:8080/api/organizations/{org}/requisitions/{rid}/budget/reserve",
        data=json.dumps(dict(budgetId=approval_budget)).encode(),headers={"Content-Type":"application/json","Authorization":"Bearer "+o,"Idempotency-Key":uid()},method="POST")
    with urllib.request.urlopen(request,timeout=30) as res: assert res.status==200
    post(ap,ot,dict(requisitionId=rid),403)
    w=post(ap,mt,dict(requisitionId=rid),201)["id"]
    return rid,w
def decision(w,token,approve=True,expected=200):
    return post(ap+"/"+w+"/decision",token,dict(approve=approve,rationale="Reviewed procurement documentation"),expected)
rid,w=approval_fixture()
decision(w,o,expected=403)
decision(w,ot,expected=403)
decision(w,mt,expected=403)
decision(w,ft,expected=403)
assert decision(w,apt)["status"]=="PENDING"
decision(w,apt,expected=409)
assert decision(w,ft)["status"]=="APPROVED"
assert sql(f"SELECT status FROM requisitions WHERE id='{rid}'")=="APPROVED"
rid,w=approval_fixture()
before=Decimal(sql(f"SELECT reservations FROM budgets WHERE id='{approval_budget}'"))
assert decision(w,apt,False)["status"]=="REJECTED"
assert Decimal(sql(f"SELECT reservations FROM budgets WHERE id='{approval_budget}'"))==before-Decimal("198")
assert sql(f"SELECT reserved FROM budget_allocations WHERE requisition_id='{rid}'")=="0.0000"
assert sql(f"SELECT count(*) FROM budget_movements WHERE requisition_id='{rid}' AND movement_type='RELEASE'")=="1"
rid,w=approval_fixture()
post(ap+"/policy",o,dict(currency="USD",financeThreshold=199),204)
decision(w,apt,expected=409)
w=post(ap,mt,dict(requisitionId=rid),201)["id"]
assert decision(w,apt)["status"]=="APPROVED"
print("Approval integration passed: roles, self approval, threshold equality, independent decisions, stale policies and rejection release")

# Concurrent decisions must create exactly one terminal decision.
rid,w=approval_fixture()
def concurrent_decision(_):
    request=urllib.request.Request("http://localhost:8080"+ap+"/"+w+"/decision",
        data=json.dumps(dict(approve=True,rationale="Concurrent approval regression")).encode(),
        headers={"Content-Type":"application/json","Authorization":"Bearer "+apt},method="POST")
    try:
        with urllib.request.urlopen(request,timeout=30) as res: return res.status
    except urllib.error.HTTPError as res: return res.code
with ThreadPoolExecutor(max_workers=2) as pool:
    results=list(pool.map(concurrent_decision,range(2)))
assert sorted(results)==[200,409],results
assert sql(f"SELECT count(*) FROM approval_decisions WHERE workflow_id='{w}'")=="1"
assert sql(f"SELECT status FROM requisitions WHERE id='{rid}'")=="APPROVED"
print("Concurrent approval decision regression passed")

# A changed allocation version invalidates an existing workflow.
rid,w=approval_fixture()
sql(f"UPDATE budget_allocations SET version=version+1 WHERE requisition_id='{rid}'")
decision(w,apt,expected=409)
assert sql(f"SELECT count(*) FROM approval_decisions WHERE workflow_id='{w}'")=="0"
assert sql(f"SELECT status FROM requisitions WHERE id='{rid}'")=="PENDING_APPROVAL"
# Force a late ledger insert failure through the unique operation key.
rid,w=approval_fixture()
before=sql(f"SELECT reservations FROM budgets WHERE id='{approval_budget}'")
sql(f"""INSERT INTO budget_movements(id,organization_id,requisition_id,budget_id,operation_key,movement_type,amount,actor_id)
VALUES ('{uid()}','{org}','{rid}','{approval_budget}','approval-rejection:{w}','RELEASE',198,'{actor}')""")
decision(w,apt,False,409)
assert sql(f"SELECT status FROM approval_workflows WHERE id='{w}'")=="PENDING"
assert sql(f"SELECT status FROM requisitions WHERE id='{rid}'")=="PENDING_APPROVAL"
assert sql(f"SELECT count(*) FROM approval_decisions WHERE workflow_id='{w}'")=="0"
assert sql(f"SELECT reserved FROM budget_allocations WHERE requisition_id='{rid}'")=="198.0000"
assert sql(f"SELECT reservations FROM budgets WHERE id='{approval_budget}'")==before
sql(f"DELETE FROM budget_movements WHERE organization_id='{org}' AND operation_key='approval-rejection:{w}'")
assert decision(w,apt,False)["status"]=="REJECTED"
print("Stale allocation and atomic rejection rollback passed")

# Purchase order issuance, replay, financial integrity and access controls.
po=f"/api/organizations/{org}/purchase-orders"
def issue(rid,key,token=mt,expected=200):
    request=urllib.request.Request("http://localhost:8080"+po,data=json.dumps(dict(requisitionId=rid)).encode(),
        headers={"Content-Type":"application/json","Authorization":"Bearer "+token,"Idempotency-Key":key},method="POST")
    try:
        with urllib.request.urlopen(request,timeout=30) as res:
            status=res.status
            result=json.load(res)
    except urllib.error.HTTPError as res:
        status=res.code
        result=None
    assert status==expected,(status,expected,result)
    return result
rid,w=approval_fixture()
issue(rid,uid(),expected=409)
assert decision(w,apt)["status"]=="APPROVED"
issue(rid,uid(),ot,403)
issue(rid,uid(),apt,403)
key=uid()
with ThreadPoolExecutor(max_workers=2) as pool:
    orders=list(pool.map(lambda _:issue(rid,key),range(2)))
assert orders[0]["id"]==orders[1]["id"]
pid=orders[0]["id"]
assert Decimal(str(orders[0]["total"]))==Decimal("198")
issue(rid,uid(),expected=409)
assert sql(f"SELECT status FROM requisitions WHERE id='{rid}'")=="ORDERED"
assert sql(f"SELECT reserved,committed FROM budget_allocations WHERE requisition_id='{rid}'")=="0.0000|198.0000"
assert sql(f"SELECT count(*) FROM budget_movements WHERE requisition_id='{rid}' AND movement_type='COMMIT'")=="1"
assert sql(f"SELECT count(*) FROM outbox_events WHERE aggregate_id='{pid}' AND event_type='PurchaseOrderIssued'")=="1"
assert get(po+"/"+pid,mt)["lines"]
get(po+"/"+pid,ot,403)
assert get(po+"/"+pid,apt)["id"]==pid
reader,reader_id=register()
sql(f"INSERT INTO memberships(organization_id,user_id,role) VALUES ('{org}','{reader_id}','APPROVER')")
get(po+"/"+pid,reader["token"],403)
assert any(x["id"]==pid for x in get(po,mt))
print("Purchase order issuance, concurrency, ledger and retrieval passed")

winner=sql(f"SELECT supplier_id FROM purchase_orders WHERE id='{pid}'")
own,other=(at,bt) if winner==sa else (bt,at)
assert get(po+"/"+pid,own)["id"]==pid
get(po+"/"+pid,other,403)
assert any(x["id"]==pid for x in get(po,own))
assert all(x["id"]!=pid for x in get(po,other))
# Reuse one approved fixture for independent negative scenarios.
# Increase the disposable fixture budget to avoid unrelated capacity failures.
sql(f"UPDATE budgets SET allocated=allocated+2000 WHERE id='{approval_budget}'")
rid,w=approval_fixture()
assert decision(w,apt)["status"]=="APPROVED"
rf=sql(f"SELECT id FROM rfqs WHERE requisition_id='{rid}'")
supplier_id=sql(f"SELECT q.supplier_id FROM quotations q JOIN rfq_awards a ON a.quotation_id=q.id WHERE a.rfq_id='{rf}'")
balance=sql(f"SELECT reservations,commitments FROM budgets WHERE id='{approval_budget}'")
def unchanged():
    assert sql(f"SELECT count(*) FROM purchase_orders WHERE requisition_id='{rid}'")=="0"
    assert sql(f"SELECT status FROM requisitions WHERE id='{rid}'")=="APPROVED"
    assert sql(f"SELECT reserved,committed FROM budget_allocations WHERE requisition_id='{rid}'")=="198.0000|0.0000"
    assert sql(f"SELECT reservations,commitments FROM budgets WHERE id='{approval_budget}'")==balance
    assert sql(f"SELECT count(*) FROM budget_movements WHERE requisition_id='{rid}' AND movement_type='COMMIT'")=="0"
sql(f"UPDATE suppliers SET status='SUSPENDED' WHERE id='{supplier_id}'")
issue(rid,uid(),expected=409)
unchanged()
sql(f"UPDATE suppliers SET status='ACTIVE' WHERE id='{supplier_id}'")
sql(f"UPDATE quotation_versions SET valid_until=current_date-1 WHERE rfq_id='{rf}'")
issue(rid,uid(),expected=409)
unchanged()
sql(f"UPDATE quotation_versions SET valid_until=current_date+10 WHERE rfq_id='{rf}'")
sql(f"UPDATE budget_allocations SET version=version+1 WHERE requisition_id='{rid}'")
issue(rid,uid(),expected=409)
unchanged()
sql(f"UPDATE budget_allocations SET version=version-1 WHERE requisition_id='{rid}'")
# Tamper with a line while retaining the approved total: failure occurs after order insertion.
sql(f"UPDATE quotation_version_lines SET unit_price=unit_price+1 WHERE rfq_id='{rf}'")
issue(rid,uid(),expected=409)
unchanged()
sql(f"UPDATE quotation_version_lines SET unit_price=unit_price-1 WHERE rfq_id='{rf}'")
# Inject a late outbox failure after commitment and requisition update.
sql("""CREATE FUNCTION test_fail_po_event() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN IF NEW.event_type='PurchaseOrderIssued' THEN RAISE EXCEPTION 'forced rollback' USING ERRCODE='23514'; END IF; RETURN NEW; END $$;
CREATE TRIGGER test_fail_po_event BEFORE INSERT ON outbox_events FOR EACH ROW EXECUTE FUNCTION test_fail_po_event();""")
try:
    issue(rid,uid(),expected=409)
    unchanged()
finally:
    sql("DROP TRIGGER test_fail_po_event ON outbox_events; DROP FUNCTION test_fail_po_event();")
assert issue(rid,uid())["status"]=="ISSUED"
print("Supplier isolation, expired quote, suspended supplier, stale approval, tampered totals and late issuance rollback passed")

# Receiving uses real approved orders and checks transaction boundaries in PostgreSQL.
receipt_path = f"{po}/{pid}/receipts"
line_id = str(get(po+"/"+pid,mt)["lines"][0]["id"])
def receipt(token, order_id, key, accepted, rejected=0, reason=None, expected=200, line=None, delivery=None):
    body = dict(deliveryReference=delivery or key, lines=[dict(
        purchaseOrderLineId=line or line_id, acceptedQuantity=accepted,
        rejectedQuantity=rejected, rejectionReason=reason)])
    req = urllib.request.Request("http://localhost:8080"+f"{po}/{order_id}/receipts",
        data=json.dumps(body).encode(), headers={"Content-Type":"application/json",
        "Authorization":"Bearer "+token, "Idempotency-Key":key}, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=30) as response:
            status, data = response.status, response.read()
    except urllib.error.HTTPError as response:
        status, data = response.code, response.read()
    assert status == expected, (status, expected, data)
    return json.loads(data) if data and status == 200 else None

first_key=uid()
first=receipt(o,pid,first_key,1,1,"Damaged")
assert receipt(o,pid,first_key,1,1,"Damaged")["id"]==first["id"]
receipt(o,pid,first_key,2,0,expected=409)
receipt(ot,pid,uid(),1,expected=403)
receipt(own,pid,uid(),1,expected=403)
receipt(o,pid,uid(),0,0,expected=400)
receipt(o,pid,uid(),0,1,expected=400)
receipt(o,pid,uid(),1,line=uid(),expected=400)
assert sql(f"SELECT status FROM purchase_orders WHERE id='{pid}'") == "PARTIALLY_RECEIVED"
assert sql(f"SELECT count(*) FROM audit_events WHERE resource_id='{first['id']}' AND action='GOODS_RECEIVED'")=="1"
assert sql(f"SELECT count(*) FROM outbox_events WHERE aggregate_id='{first['id']}' AND event_type='GoodsReceived'")=="1"
receipt(o,pid,uid(),1)
assert sql(f"SELECT status FROM purchase_orders WHERE id='{pid}'") == "RECEIVED"
assert sql(f"SELECT sum(accepted_quantity),sum(rejected_quantity) FROM goods_receipt_lines WHERE purchase_order_id='{pid}'") == "2.0000|1.0000"

# Two independent deliveries race for the final quantity.
rid,w=approval_fixture()
assert decision(w,apt)["status"]=="APPROVED"
race_order=issue(rid,uid())
race_id=race_order["id"]
race_line=str(get(po+"/"+race_id,mt)["lines"][0]["id"])
def race_receipt(_):
    try:
        receipt(o,race_id,uid(),2,line=race_line)
        return 200
    except AssertionError as exc:
        return exc.args[0][0]
with ThreadPoolExecutor(max_workers=2) as pool:
    statuses=sorted(pool.map(race_receipt,range(2)))
assert statuses==[200,409], statuses
assert sql(f"SELECT sum(accepted_quantity) FROM goods_receipt_lines WHERE purchase_order_id='{race_id}'") == "2.0000"
assert sql(f"SELECT count(*) FROM goods_receipts WHERE purchase_order_id='{race_id}'") == "1"

# A failure after writing the receipt must roll back its lines, status, audit and event.
rid,w=approval_fixture()
assert decision(w,apt)["status"]=="APPROVED"
rollback_order=issue(rid,uid())
rollback_id=rollback_order["id"]
rollback_line=str(get(po+"/"+rollback_id,mt)["lines"][0]["id"])
audit_before=sql(f"SELECT count(*) FROM audit_events WHERE organization_id='{org}' AND action='GOODS_RECEIVED'")
outbox_before=sql(f"SELECT count(*) FROM outbox_events WHERE organization_id='{org}' AND event_type='GoodsReceived'")
sql("""CREATE FUNCTION test_fail_receipt_event() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN IF NEW.event_type='GoodsReceived' THEN RAISE EXCEPTION 'forced rollback' USING ERRCODE='23514'; END IF; RETURN NEW; END $$;
CREATE TRIGGER test_fail_receipt_event BEFORE INSERT ON outbox_events FOR EACH ROW EXECUTE FUNCTION test_fail_receipt_event();""")
try:
    receipt(o,rollback_id,uid(),1,line=rollback_line,expected=409)
    assert sql(f"SELECT count(*) FROM goods_receipts WHERE purchase_order_id='{rollback_id}'") == "0"
    assert sql(f"SELECT count(*) FROM goods_receipt_lines WHERE purchase_order_id='{rollback_id}'") == "0"
    assert sql(f"SELECT status FROM purchase_orders WHERE id='{rollback_id}'") == "ISSUED"
    assert sql(f"SELECT count(*) FROM audit_events WHERE organization_id='{org}' AND action='GOODS_RECEIVED'") == audit_before
    assert sql(f"SELECT count(*) FROM outbox_events WHERE organization_id='{org}' AND event_type='GoodsReceived'") == outbox_before
finally:
    sql("DROP TRIGGER test_fail_receipt_event ON outbox_events; DROP FUNCTION test_fail_receipt_event();")
print("Goods receipt partial acceptance, rejection, replacement, isolation, replay, concurrency and rollback passed")

# Three-way matching recognizes partial invoices against accepted quantities only.
invoice_path=f"{po}/{pid}/invoices"
def invoice(token,key,number,quantity,price=100,expected=200,order_id=pid,order_line=line_id):
    body=dict(invoiceNumber=number,lines=[dict(purchaseOrderLineId=order_line,quantity=quantity,unitPrice=price)])
    req=urllib.request.Request("http://localhost:8080"+f"{po}/{order_id}/invoices",data=json.dumps(body).encode(),
        headers={"Content-Type":"application/json","Authorization":"Bearer "+token,"Idempotency-Key":key},method="POST")
    try:
        with urllib.request.urlopen(req,timeout=30) as response: status,data=response.status,response.read()
    except urllib.error.HTTPError as response: status,data=response.code,response.read()
    assert status==expected,(status,expected,data)
    return json.loads(data) if status==200 else None
invoice(ot,uid(),uid(),1,expected=403)
invoice(own,uid(),uid(),1,expected=403)
invoice(o,uid(),uid(),1,price=101,expected=409)
invoice_key=uid()
invoice_number=uid()
first_invoice=invoice(o,invoice_key,invoice_number,1)
assert invoice(o,invoice_key,invoice_number,1)["id"]==first_invoice["id"]
invoice(o,invoice_key,invoice_number,2,expected=409)
invoice(o,uid(),invoice_number,1,expected=409)
assert Decimal(sql(f"SELECT recognized FROM budget_allocations WHERE requisition_id='{orders[0]['requisition_id']}'"))==Decimal('99')
invoice(o,uid(),uid(),2,expected=409)
invoice(o,uid(),uid(),1)
assert sql(f"SELECT count(*) FROM supplier_invoices WHERE purchase_order_id='{pid}'")=="2"
assert sql(f"SELECT count(*) FROM outbox_events WHERE event_type='InvoiceApproved' AND payload->>'purchaseOrderId'='{pid}'")=="2"
def credit(token,key,number,amount,reason="Price adjustment",expected=200):
    body=dict(creditNumber=number,amount=amount,reason=reason)
    req=urllib.request.Request("http://localhost:8080"+invoice_path+"/"+first_invoice["id"]+"/credits",
        data=json.dumps(body).encode(),headers={"Content-Type":"application/json",
        "Authorization":"Bearer "+token,"Idempotency-Key":key},method="POST")
    try:
        with urllib.request.urlopen(req,timeout=30) as response: status,data=response.status,response.read()
    except urllib.error.HTTPError as response: status,data=response.code,response.read()
    assert status==expected,(status,expected,data)
    return json.loads(data) if status==200 else None
credit(ot,uid(),uid(),10,expected=403)
credit(o,uid(),uid(),0,expected=400)
credit(o,uid(),uid(),0.001,expected=400)
credit_key=uid()
credit_number=uid()
first_credit=credit(o,credit_key,credit_number,10)
assert credit(o,credit_key,credit_number,10)["id"] == first_credit["id"]
assert any(item["id"] == first_invoice["id"] for item in get(invoice_path,o))
assert any(item["id"] == first_credit["id"] for item in get(invoice_path+"/"+first_invoice["id"],o)["credits"])
get(invoice_path,ot,403)
get(invoice_path+"/"+first_invoice["id"],own,403)
credit(o,credit_key,credit_number,11,expected=409)
credit(o,uid(),credit_number,10,expected=409)
credit(o,uid(),uid(),90,expected=409)
assert Decimal(sql(f"SELECT recognized FROM budget_allocations WHERE requisition_id='{orders[0]['requisition_id']}'")) == Decimal('188')
assert sql(f"SELECT count(*) FROM outbox_events WHERE aggregate_id='{first_credit['id']}' AND event_type='CreditNoteRecorded'")=="1"
def concurrent_credit(_):
    try:
        credit(o,uid(),uid(),60)
        return 200
    except AssertionError as exc:
        return exc.args[0][0]
with ThreadPoolExecutor(max_workers=2) as pool:
    assert sorted(pool.map(concurrent_credit,range(2))) == [200,409]
credit_balance=sql(f"SELECT committed,recognized FROM budget_allocations WHERE requisition_id='{orders[0]['requisition_id']}'")
credit_count=sql(f"SELECT count(*) FROM invoice_credit_notes WHERE invoice_id='{first_invoice['id']}'")
sql("""CREATE FUNCTION test_fail_credit_event() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN IF NEW.event_type='CreditNoteRecorded' THEN RAISE EXCEPTION 'forced rollback' USING ERRCODE='23514'; END IF; RETURN NEW; END $$;
CREATE TRIGGER test_fail_credit_event BEFORE INSERT ON outbox_events FOR EACH ROW EXECUTE FUNCTION test_fail_credit_event();""")
try:
    credit(o,uid(),uid(),1,expected=409)
    assert sql(f"SELECT count(*) FROM invoice_credit_notes WHERE invoice_id='{first_invoice['id']}'") == credit_count
    assert sql(f"SELECT committed,recognized FROM budget_allocations WHERE requisition_id='{orders[0]['requisition_id']}'") == credit_balance
finally:
    sql("DROP TRIGGER test_fail_credit_event ON outbox_events; DROP FUNCTION test_fail_credit_event();")
def race_invoice(_):
    try:
        invoice(o,uid(),uid(),2,order_id=race_id,order_line=race_line)
        return 200
    except AssertionError as exc:
        return exc.args[0][0]
with ThreadPoolExecutor(max_workers=2) as pool:
    assert sorted(pool.map(race_invoice,range(2))) == [200,409]
assert sql(f"SELECT count(*) FROM supplier_invoices WHERE purchase_order_id='{race_id}'") == "1"
receipt(o,rollback_id,uid(),1,line=rollback_line)
invoice(o,uid(),uid(),2,expected=409,order_id=rollback_id,order_line=rollback_line)
prior_balance=sql(f"SELECT committed,recognized FROM budget_allocations WHERE requisition_id='{rollback_order['requisition_id']}'")
sql("""CREATE FUNCTION test_fail_invoice_event() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN IF NEW.event_type='InvoiceApproved' THEN RAISE EXCEPTION 'forced rollback' USING ERRCODE='23514'; END IF; RETURN NEW; END $$;
CREATE TRIGGER test_fail_invoice_event BEFORE INSERT ON outbox_events FOR EACH ROW EXECUTE FUNCTION test_fail_invoice_event();""")
try:
    invoice(o,uid(),uid(),1,expected=409,order_id=rollback_id,order_line=rollback_line)
    assert sql(f"SELECT count(*) FROM supplier_invoices WHERE purchase_order_id='{rollback_id}'") == "0"
    assert sql(f"SELECT committed,recognized FROM budget_allocations WHERE requisition_id='{rollback_order['requisition_id']}'") == prior_balance
finally:
    sql("DROP TRIGGER test_fail_invoice_event ON outbox_events; DROP FUNCTION test_fail_invoice_event();")
print("Invoice matching, partial recognition, tenant denial, duplicate and replay checks passed")
