<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { api, type Requisition } from '../api'

const route = useRoute()
const organizationId = String(route.query.org ?? '')
const id = String(route.params.id)
const requisition = ref<Requisition | null>(null)
const error = ref('')
const loading = ref(true)
const submitting = ref(false)

async function load() {
  error.value = ''; loading.value = true
  try { requisition.value = await api.requisition(organizationId, id) }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Unable to load requisition' }
  finally { loading.value = false }
}
async function submit() {
  if (!confirm('Submit this requisition for review?')) return
  error.value = ''; submitting.value = true
  try { requisition.value = await api.submitRequisition(organizationId, id) }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Unable to submit requisition' }
  finally { submitting.value = false }
}
onMounted(load)
</script>
<template>
  <section class="workspace narrow"><p><RouterLink to="/dashboard">← All requisitions</RouterLink></p>
    <p v-if="loading" role="status">Loading requisition…</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <template v-if="requisition"><div class="page-heading"><div><p class="eyebrow">{{ requisition.reference }}</p><h1>{{ requisition.justification }}</h1><span class="status">{{ requisition.status }}</span></div>
      <button v-if="requisition.status === 'DRAFT'" class="button" :disabled="submitting" @click="submit">{{ submitting ? 'Submitting…' : 'Submit for review' }}</button></div>
      <div class="panel"><h2>Estimated items</h2><div class="table-wrap"><table><thead><tr><th>Description</th><th>Specifications</th><th>Quantity</th><th>Unit</th><th>Estimated unit cost</th></tr></thead>
        <tbody><tr v-for="(line, index) in requisition.lines" :key="index"><td>{{ line.description }}</td><td>{{ line.specifications || '—' }}</td><td>{{ line.quantity }}</td><td>{{ line.unit }}</td><td>{{ line.estimatedUnitCost }} {{ requisition.currency }}</td></tr></tbody></table></div></div>
    </template>
  </section>
</template>
