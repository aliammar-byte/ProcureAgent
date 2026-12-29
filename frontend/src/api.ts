import { auth, setSession, type Session } from './session'

const base = import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080'

export interface Organization {
  id: string
  name: string
  baseCurrency: string
  timezone: string
  roles: string[]
}

export interface Member {
  userId: string
  email: string
  role: string
}

export interface Invitation {
  id: string
  organizationId: string
  email: string
  role: string
  supplierId: string | null
  token: string
  expiresAt: string
}

export interface RequisitionLine {
  description: string
  specifications: string
  quantity: number
  unit: string
  estimatedUnitCost: number
}

export interface Requisition {
  id: string
  organizationId: string
  reference: string
  requesterId: string
  justification: string
  currency: string
  status: string
  version: number
  lines: RequisitionLine[]
}

export interface Supplier {
  id: string
  organizationId: string
  legalName: string
  tradingName: string | null
  contactEmail: string
  category: string
  countryCode: string
  status: string
  riskStatus: string
  version: number
}

export interface SupplierDocument {
  id: string
  documentType: string
  filename: string
  expiresOn: string
  reviewed: boolean
}

export async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const headers = new Headers(options.headers)
  if (options.body && !(options.body instanceof FormData)) headers.set('Content-Type', 'application/json')
  if (auth.session) headers.set('Authorization', `Bearer ${auth.session.token}`)
  const response = await fetch(`${base}${path}`, { ...options, headers })
  if (response.status === 401 && auth.session) setSession(null)
  if (!response.ok) {
    const problem = await response.json().catch(() => ({})) as { detail?: string }
    throw new Error(problem.detail ?? `Request failed (${response.status})`)
  }
  if (response.status === 204) return undefined as T
  return await response.json() as T
}

export const api = {
  register: (data: { email: string; password: string; organizationName: string; baseCurrency: string; timezone: string }) =>
    request<Session>('/api/auth/register', { method: 'POST', body: JSON.stringify(data) }),
  login: (data: { email: string; password: string }) =>
    request<Session>('/api/auth/login', { method: 'POST', body: JSON.stringify(data) }),
  logout: () => request<void>('/api/auth/logout', { method: 'POST' }),
  organizations: () => request<Organization[]>('/api/organizations'),
  members: (orgId: string) => request<Member[]>(`/api/organizations/${orgId}/members`),
  invite: (orgId: string, email: string, role: string, supplierId: string | null) =>
    request<Invitation>(`/api/organizations/${orgId}/invitations`, { method: 'POST', body: JSON.stringify({ email, role, supplierId }) }),
  acceptInvite: (token: string) => request<Member>('/api/invitations/accept', { method: 'POST', body: JSON.stringify({ token }) }),
  removeMember: (orgId: string, userId: string, role: string) =>
    request<void>(`/api/organizations/${orgId}/members/${userId}/roles/${role}`, { method: 'DELETE' }),
  requisitions: (orgId: string) => request<Requisition[]>(`/api/organizations/${orgId}/requisitions`),
  requisition: (orgId: string, id: string) => request<Requisition>(`/api/organizations/${orgId}/requisitions/${id}`),
  createRequisition: (orgId: string, key: string, data: object) => request<Requisition>(`/api/organizations/${orgId}/requisitions`, {
    method: 'POST', headers: { 'Idempotency-Key': key }, body: JSON.stringify(data),
  }),
  submitRequisition: (orgId: string, id: string) => request<Requisition>(`/api/organizations/${orgId}/requisitions/${id}/submit`, { method: 'POST' }),
  suppliers: (orgId: string) => request<Supplier[]>(`/api/organizations/${orgId}/suppliers`),
  supplier: (orgId: string, id: string) => request<Supplier>(`/api/organizations/${orgId}/suppliers/${id}`),
  createSupplier: (orgId: string, data: object) => request<Supplier>(`/api/organizations/${orgId}/suppliers`, { method: 'POST', body: JSON.stringify(data) }),
  uploadSupplierDocument: (orgId: string, id: string, file: File, expiresOn: string) => {
    const form = new FormData()
    form.append('file', file)
    form.append('expiresOn', expiresOn)
    return request<SupplierDocument>(`/api/organizations/${orgId}/suppliers/${id}/documents`, { method: 'POST', body: form })
  },
  reviewSupplierDocument: (orgId: string, id: string, documentId: string) =>
    request<SupplierDocument>(`/api/organizations/${orgId}/suppliers/${id}/documents/${documentId}/review`, { method: 'POST' }),
  supplierDocuments: (orgId: string, id: string) =>
    request<SupplierDocument[]>(`/api/organizations/${orgId}/suppliers/${id}/documents`),
  downloadSupplierDocument: async (orgId: string, id: string, documentId: string): Promise<Blob> => {
    const response = await fetch(`${base}/api/organizations/${orgId}/suppliers/${id}/documents/${documentId}/download`, {
      headers: { Authorization: `Bearer ${auth.session?.token ?? ''}` },
    })
    if (!response.ok) throw new Error(`Download failed (${response.status})`)
    return response.blob()
  },
  activateSupplier: (orgId: string, id: string, reason: string) =>
    request<Supplier>(`/api/organizations/${orgId}/suppliers/${id}/activate`, { method: 'POST', body: JSON.stringify({ reason }) }),
  suspendSupplier: (orgId: string, id: string, reason: string) =>
    request<Supplier>(`/api/organizations/${orgId}/suppliers/${id}/suspend`, { method: 'POST', body: JSON.stringify({ reason }) }),
}
