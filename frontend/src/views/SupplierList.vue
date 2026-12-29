<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { api, type Organization, type Supplier } from '../api'
import { auth } from '../session'

const organizations = ref<Organization[]>([])
const selected = ref(auth.session?.organizationId ?? '')
const suppliers = ref<Supplier[]>([])
const error = ref('')
const loading = ref(true)
const creating = ref(false)
const form = reactive({ legalName: '', tradingName: '', contactEmail: '', category: '', countryCode: 'US' })

async function load() {
  if (!selected.value) return
  loading.value = true; error.value = ''
  try { suppliers.value = await api.suppliers(selected.value) }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Unable to load suppliers' }
  finally { loading.value = false }
}
async function create() {
  error.value = ''; creating.value = true
  try {
    await api.createSupplier(selected.value, form)
    form.legalName = ''; form.tradingName = ''; form.contactEmail = ''; form.category = ''
    await load()
  } catch (cause) { error.value = cause instanceof Error ? cause.message : 'Unable to create supplier' }
  finally { creating.value = false }
}
onMounted(async () => {
  try { organizations.value = await api.organizations() }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Unable to load organizations' }
})
watch(selected, load, { immediate: true })
</script>
<template>
  <section class="workspace"><div class="page-heading"><div><p class="eyebrow">Supplier directory</p><h1>Suppliers</h1><p>Review and track suppliers within your organization.</p></div></div>
    <div class="toolbar"><label>Organization <select v-model="selected"><option v-for="org in organizations" :key="org.id" :value="org.id">{{ org.name }}</option></select></label><button class="button secondary" @click="load">Refresh</button></div>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <div class="panel"><h2>Add supplier</h2><p>New suppliers remain pending until their registration document is reviewed.</p>
      <form @submit.prevent="create"><div class="form-grid"><label>Legal name <input v-model="form.legalName" required maxlength="200" /></label><label>Trading name <input v-model="form.tradingName" maxlength="200" /></label></div>
        <div class="form-grid"><label>Contact email <input v-model="form.contactEmail" type="email" required /></label><label>Category <input v-model="form.category" required /></label></div>
        <label>Country code <input v-model="form.countryCode" pattern="[A-Z]{2}" maxlength="2" required /></label>
        <button class="button" :disabled="creating">{{ creating ? 'Adding…' : 'Add supplier' }}</button></form></div>
    <h2>Directory</h2><p v-if="loading" role="status">Loading suppliers…</p>
    <div v-else-if="!suppliers.length" class="empty-state">No suppliers in this organization yet.</div>
    <div v-else class="table-wrap"><table><thead><tr><th>Legal name</th><th>Category</th><th>Status</th><th>Risk data</th><th></th></tr></thead>
      <tbody><tr v-for="supplier in suppliers" :key="supplier.id"><td>{{ supplier.legalName }}</td><td>{{ supplier.category }}</td><td><span class="status">{{ supplier.status }}</span></td><td>{{ supplier.riskStatus }}</td><td><RouterLink :to="`/suppliers/${supplier.id}?org=${selected}`">View</RouterLink></td></tr></tbody></table></div>
  </section>
</template>
