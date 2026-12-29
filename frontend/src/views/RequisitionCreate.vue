<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { api, type Organization } from '../api'
import { auth } from '../session'

const router = useRouter()
const organizations = ref<Organization[]>([])
const organizationId = ref(auth.session?.organizationId ?? '')
const error = ref('')
const loading = ref(false)
const requestKey = crypto.randomUUID()
const form = reactive({ justification: '', department: '', costCenter: '', category: '', requiredDeliveryDate: '', currency: 'USD', procurementMethod: 'DIRECT', priority: 'NORMAL', lines: [{ description: '', specifications: '', quantity: 1, unit: 'each', estimatedUnitCost: 0 }] })

onMounted(async () => {
  try { organizations.value = await api.organizations() }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Unable to load workspaces' }
})
watch(organizationId, id => {
  const organization = organizations.value.find(item => item.id === id)
  if (organization) form.currency = organization.baseCurrency
})
function addLine() { form.lines.push({ description: '', specifications: '', quantity: 1, unit: 'each', estimatedUnitCost: 0 }) }
async function submit() {
  error.value = ''; loading.value = true
  try {
    const created = await api.createRequisition(organizationId.value, requestKey, form)
    await router.push(`/requisitions/${created.id}?org=${organizationId.value}`)
  } catch (cause) { error.value = cause instanceof Error ? cause.message : 'Unable to create requisition' }
  finally { loading.value = false }
}
</script>
<template>
  <section class="workspace narrow"><div class="page-heading"><div><p class="eyebrow">New purchase need</p><h1>Create requisition</h1><p>Document the business need and estimated line items.</p></div></div>
    <form class="panel" @submit.prevent="submit">
      <label>Organization <select v-model="organizationId" required><option v-for="org in organizations" :key="org.id" :value="org.id">{{ org.name }}</option></select></label>
      <label>Business justification <textarea v-model="form.justification" rows="3" required /></label>
      <div class="form-grid"><label>Department <input v-model="form.department" required /></label><label>Cost center <input v-model="form.costCenter" required /></label></div>
      <div class="form-grid"><label>Category <input v-model="form.category" required /></label><label>Required by <input v-model="form.requiredDeliveryDate" type="date" required /></label></div>
      <div class="form-grid"><label>Currency <input v-model="form.currency" pattern="[A-Z]{3}" maxlength="3" required /></label><label>Method <select v-model="form.procurementMethod"><option value="DIRECT">Direct</option><option value="COMPETITIVE">Competitive</option></select></label></div>
      <label>Priority <select v-model="form.priority"><option value="LOW">Low</option><option value="NORMAL">Normal</option><option value="HIGH">High</option></select></label>
      <div class="section-heading"><h2>Line items</h2><button type="button" class="text-button" @click="addLine">Add line</button></div>
      <div v-for="(line, index) in form.lines" :key="index" class="line-card">
        <div class="form-grid"><label>Description <input v-model="line.description" required /></label><label>Specifications <input v-model="line.specifications" /></label></div>
        <div class="form-grid three"><label>Quantity <input v-model.number="line.quantity" type="number" step="0.0001" min="0.0001" required /></label><label>Unit <input v-model="line.unit" required /></label><label>Estimated unit cost <input v-model.number="line.estimatedUnitCost" type="number" step="0.0001" min="0" required /></label></div>
        <button v-if="form.lines.length > 1" type="button" class="text-button danger" @click="form.lines.splice(index, 1)">Remove line</button>
      </div>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <div class="actions"><button class="button" :disabled="loading">{{ loading ? 'Saving…' : 'Save draft' }}</button><RouterLink class="button secondary" to="/dashboard">Cancel</RouterLink></div>
    </form>
  </section>
</template>
