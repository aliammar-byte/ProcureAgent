<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { api, type Organization, type Requisition } from '../api'
import { auth } from '../session'

const organizations = ref<Organization[]>([])
const selected = ref(auth.session?.organizationId ?? '')
const requisitions = ref<Requisition[]>([])
const error = ref('')
const loading = ref(true)

async function loadOrganizations() {
  try {
    organizations.value = await api.organizations()
    if (!organizations.value.some(org => org.id === selected.value)) selected.value = organizations.value[0]?.id ?? ''
  } catch (cause) { error.value = cause instanceof Error ? cause.message : 'Unable to load workspaces' }
}
async function loadRequisitions() {
  if (!selected.value) return
  error.value = ''; loading.value = true
  try { requisitions.value = await api.requisitions(selected.value) }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Unable to load requisitions' }
  finally { loading.value = false }
}
onMounted(loadOrganizations)
watch(selected, loadRequisitions, { immediate: true })
</script>
<template>
  <section class="workspace">
    <div class="page-heading"><div><p class="eyebrow">Workspace overview</p><h1>Requisitions</h1><p>Track purchasing needs and their review status.</p></div>
      <RouterLink class="button" to="/requisitions/new">New requisition</RouterLink></div>
    <div class="toolbar"><label>Organization
      <select v-model="selected"><option v-for="org in organizations" :key="org.id" :value="org.id">{{ org.name }}</option></select>
    </label><button class="button secondary" @click="loadRequisitions">Refresh</button></div>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="loading" role="status">Loading requisitions…</p>
    <div v-else-if="!requisitions.length" class="empty-state"><h2>No requisitions yet</h2><p>Create a request to start a traceable purchasing process.</p><RouterLink to="/requisitions/new">Create requisition</RouterLink></div>
    <div v-else class="table-wrap"><table><thead><tr><th>Reference</th><th>Need</th><th>Status</th><th>Currency</th><th></th></tr></thead>
      <tbody><tr v-for="req in requisitions" :key="req.id"><td>{{ req.reference }}</td><td>{{ req.justification }}</td><td><span class="status">{{ req.status }}</span></td><td>{{ req.currency }}</td><td><RouterLink :to="`/requisitions/${req.id}?org=${selected}`">View</RouterLink></td></tr></tbody></table></div>
  </section>
</template>
