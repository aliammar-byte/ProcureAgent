<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { api, type InvoiceRecord, type Organization, type PurchaseOrder } from '../api'
import { auth } from '../session'

const organizations = ref<Organization[]>([])
const selected = ref(auth.session?.organizationId ?? '')
const orders = ref<PurchaseOrder[]>([])
const orderId = ref('')
const order = ref<PurchaseOrder | null>(null)
const invoices = ref<InvoiceRecord[]>([])
const invoiceId = ref('')
const invoice = ref<InvoiceRecord | null>(null)
const invoiceNumber = ref('')
const quantities = ref<Record<string, string>>({})
const prices = ref<Record<string, string>>({})
const creditNumber = ref('')
const creditAmount = ref('')
const creditReason = ref('')
const invoiceKey = ref(crypto.randomUUID())
const creditKey = ref(crypto.randomUUID())
const error = ref('')
const notice = ref('')
const busy = ref(false)
const isFinance = computed(() => organizations.value.find(item => item.id === selected.value)?.roles.some(role => ['OWNER', 'FINANCE_OFFICER'].includes(role)) ?? false)

function message(cause: unknown) { error.value = cause instanceof Error ? cause.message : 'Request failed' }
async function loadOrganizations() {
  try { organizations.value = await api.organizations(); await loadOrders() }
  catch (cause) { message(cause) }
}
async function loadOrders() {
  orderId.value = ''; order.value = null; invoices.value = []; invoice.value = null; error.value = ''
  if (!selected.value || !isFinance.value) return
  try { orders.value = await api.orders(selected.value) }
  catch (cause) { message(cause) }
}
async function loadOrder() {
  order.value = null; invoices.value = []; invoice.value = null; invoiceId.value = ''; error.value = ''
  if (!orderId.value) return
  try {
    order.value = await api.order(selected.value, orderId.value)
    invoices.value = await api.invoices(selected.value, orderId.value)
    quantities.value = {}; prices.value = {}
  } catch (cause) { message(cause) }
}
async function loadInvoice() {
  invoice.value = null
  if (!invoiceId.value) return
  try { invoice.value = await api.invoice(selected.value, orderId.value, invoiceId.value) }
  catch (cause) { message(cause) }
}
async function submitInvoice() {
  const lines = (order.value?.lines ?? []).filter(line => quantities.value[line.id])
    .map(line => ({ purchaseOrderLineId: line.id, quantity: quantities.value[line.id], unitPrice: prices.value[line.id] }))
  if (!lines.length) { error.value = 'Enter a quantity for at least one order line.'; return }
  if (!confirm('Approve this invoice and recognize its matched amount against the budget?')) return
  busy.value = true; error.value = ''; notice.value = ''
  try {
    await api.approveInvoice(selected.value, orderId.value, invoiceKey.value, { invoiceNumber: invoiceNumber.value, lines })
    invoiceKey.value = crypto.randomUUID(); invoiceNumber.value = ''; notice.value = 'Invoice approved.'
    await loadOrder()
  } catch (cause) { message(cause) }
  finally { busy.value = false }
}
async function submitCredit() {
  if (!confirm('Record this credit note and reduce recognized expenditure?')) return
  busy.value = true; error.value = ''; notice.value = ''
  try {
    await api.creditInvoice(selected.value, orderId.value, invoiceId.value, creditKey.value,
      { creditNumber: creditNumber.value, amount: creditAmount.value, reason: creditReason.value })
    creditKey.value = crypto.randomUUID(); creditNumber.value = ''; creditAmount.value = ''; creditReason.value = ''
    notice.value = 'Credit note recorded.'; await loadInvoice()
  } catch (cause) { message(cause) }
  finally { busy.value = false }
}
watch(selected, loadOrders)
watch(orderId, loadOrder)
watch(invoiceId, loadInvoice)
onMounted(loadOrganizations)
</script>

<template>
  <section class="workspace narrow">
    <div class="page-heading"><div><p class="eyebrow">Finance</p><h1>Invoices and credits</h1><p>Match invoices to accepted deliveries and record credit notes.</p></div></div>
    <label>Organization <select v-model="selected"><option v-for="org in organizations" :key="org.id" :value="org.id">{{ org.name }}</option></select></label>
    <p v-if="error" class="error" role="alert">{{ error }}</p><p v-if="notice" role="status">{{ notice }}</p>
    <p v-if="!isFinance">Invoice access requires the owner or finance officer role.</p>
    <template v-else>
      <label>Purchase order <select v-model="orderId"><option value="">Select an order</option><option v-for="item in orders" :key="item.id" :value="item.id">{{ item.reference }} · {{ item.supplier_name }} · {{ item.status }}</option></select></label>
      <template v-if="order">
        <div class="panel spaced"><h2>Approve an invoice</h2><p>Only exact unit prices and accepted quantities are currently supported.</p>
          <form @submit.prevent="submitInvoice"><label>Supplier invoice number <input v-model="invoiceNumber" maxlength="120" required /></label>
            <div v-for="line in order.lines" :key="line.id" class="line-card"><strong>{{ line.description }}</strong><p>Ordered {{ line.quantity }} {{ line.unit }}</p>
              <div class="form-grid"><label>Invoice quantity <input v-model="quantities[line.id]" type="text" inputmode="decimal" pattern="[0-9]+(\.[0-9]{1,4})?" /></label><label>Invoice unit price <input v-model="prices[line.id]" type="text" inputmode="decimal" pattern="[0-9]+(\.[0-9]{1,4})?" /></label></div></div>
            <button class="button" :disabled="busy">Approve matched invoice</button></form></div>
        <div class="panel spaced"><h2>Recorded invoices</h2><p v-if="!invoices.length">No invoices recorded for this order.</p>
          <label v-else>Invoice <select v-model="invoiceId"><option value="">Select an invoice</option><option v-for="item in invoices" :key="item.id" :value="item.id">{{ item.invoice_number }} · {{ item.total }} {{ item.currency }}</option></select></label>
          <template v-if="invoice"><p>Status {{ invoice.status }} · Total {{ invoice.total_exact ?? invoice.total }} {{ invoice.currency }}</p>
            <h3>Credit notes</h3><p v-if="!invoice.credits?.length">No credit notes recorded.</p><ul v-else><li v-for="credit in invoice.credits" :key="credit.id">{{ credit.credit_number }} · {{ credit.amount }} {{ invoice.currency }} · {{ credit.reason }}</li></ul>
            <form @submit.prevent="submitCredit"><label>Credit note number <input v-model="creditNumber" maxlength="120" required /></label><label>Amount <input v-model="creditAmount" type="text" inputmode="decimal" pattern="[0-9]+(\.[0-9]{1,4})?" required /></label><label>Reason <textarea v-model="creditReason" maxlength="4000" required /></label><button class="button" :disabled="busy">Record credit note</button></form>
          </template></div>
      </template>
    </template>
  </section>
</template>
