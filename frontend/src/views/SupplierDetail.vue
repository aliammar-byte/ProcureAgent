<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { api, type Supplier, type SupplierDocument } from '../api'

const route = useRoute()
const organizationId = String(route.query.org ?? '')
const id = String(route.params.id)
const supplier = ref<Supplier | null>(null)
const documents = ref<SupplierDocument[]>([])
const file = ref<File | null>(null)
const expiresOn = ref('')
const reason = ref('')
const error = ref('')
const busy = ref(false)

async function load() {
  error.value = ''
  try {
    supplier.value = await api.supplier(organizationId, id)
    documents.value = await api.supplierDocuments(organizationId, id)
  }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Unable to load supplier' }
}
async function upload() {
  if (!file.value) return
  busy.value = true; error.value = ''
  try {
    await api.uploadSupplierDocument(organizationId, id, file.value, expiresOn.value)
    documents.value = await api.supplierDocuments(organizationId, id)
  }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Upload failed' }
  finally { busy.value = false }
}
async function review(documentId: string) {
  if (!confirm('Mark this document as reviewed?')) return
  busy.value = true; error.value = ''
  try {
    await api.reviewSupplierDocument(organizationId, id, documentId)
    documents.value = await api.supplierDocuments(organizationId, id)
  }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Review failed' }
  finally { busy.value = false }
}
async function download(documentId: string) {
  error.value = ''
  try {
    const blob = await api.downloadSupplierDocument(organizationId, id, documentId)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url; link.download = 'registration.pdf'; link.click()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (cause) { error.value = cause instanceof Error ? cause.message : 'Download failed' }
}
async function transition(next: 'activate' | 'suspend') {
  if (!reason.value.trim() || !confirm(`${next === 'activate' ? 'Activate' : 'Suspend'} this supplier?`)) return
  busy.value = true; error.value = ''
  try {
    supplier.value = next === 'activate'
      ? await api.activateSupplier(organizationId, id, reason.value)
      : await api.suspendSupplier(organizationId, id, reason.value)
    reason.value = ''
  } catch (cause) { error.value = cause instanceof Error ? cause.message : 'Status change failed' }
  finally { busy.value = false }
}
onMounted(load)
</script>
<template>
  <section class="workspace narrow"><p><RouterLink to="/suppliers">← Supplier directory</RouterLink></p><p v-if="error" class="error" role="alert">{{ error }}</p>
    <template v-if="supplier"><div class="page-heading"><div><p class="eyebrow">Supplier record</p><h1>{{ supplier.legalName }}</h1><span class="status">{{ supplier.status }}</span></div></div>
      <div class="panel"><h2>Profile</h2><p>Category: {{ supplier.category }} · Country: {{ supplier.countryCode }}</p><p>Contact: {{ supplier.contactEmail }}</p><p>Risk information: {{ supplier.riskStatus }}. No external verification has been performed.</p></div>
      <div class="panel spaced"><h2>Registration document</h2><p>Upload a readable PDF, no larger than 5 MB. A manager must review it before activation.</p>
        <form @submit.prevent="upload"><label>PDF document <input type="file" accept="application/pdf" required @change="file = ($event.target as HTMLInputElement).files?.[0] ?? null" /></label>
          <label>Expiry date <input v-model="expiresOn" type="date" required /></label><button class="button" :disabled="busy">Upload</button></form>
        <div v-for="item in documents" :key="item.id" class="document-row"><p>{{ item.filename }} · Expires {{ item.expiresOn }} · {{ item.reviewed ? 'Reviewed' : 'Pending review' }}</p>
          <button class="text-button" @click="download(item.id)">Download</button>
          <button v-if="!item.reviewed" class="button secondary" :disabled="busy" @click="review(item.id)">Mark reviewed</button></div></div>
      <div class="panel spaced"><h2>Lifecycle decision</h2><label>Reason <textarea v-model="reason" rows="2" /></label>
        <div class="actions"><button v-if="supplier.status === 'PENDING_REVIEW' || supplier.status === 'SUSPENDED'" class="button" :disabled="busy || !reason.trim()" @click="transition('activate')">Activate</button>
        <button v-if="supplier.status === 'ACTIVE'" class="button secondary" :disabled="busy || !reason.trim()" @click="transition('suspend')">Suspend</button></div></div>
    </template>
  </section>
</template>
