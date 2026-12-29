<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { api, type Invitation, type Member, type Organization, type Supplier } from '../api'
import { auth } from '../session'

const organizations = ref<Organization[]>([])
const selected = ref(auth.session?.organizationId ?? '')
const members = ref<Member[]>([])
const suppliers = ref<Supplier[]>([])
const email = ref('')
const role = ref('REQUESTER')
const supplierId = ref('')
const inviteToken = ref<Invitation | null>(null)
const acceptToken = ref('')
const message = ref('')
const error = ref('')
const busy = ref(false)
const isOwner = computed(() => organizations.value.find(org => org.id === selected.value)?.roles.includes('OWNER') ?? false)

async function load() {
  error.value = ''
  if (!selected.value || !isOwner.value) { members.value = []; return }
  try {
    members.value = await api.members(selected.value)
    suppliers.value = await api.suppliers(selected.value)
  }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Unable to load members' }
}
onMounted(async () => {
  try { organizations.value = await api.organizations(); await load() }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Unable to load organizations' }
})
watch(selected, load)
async function invite() {
  busy.value = true; error.value = ''; inviteToken.value = null
  try {
    inviteToken.value = await api.invite(selected.value, email.value, role.value,
      role.value === 'SUPPLIER' ? supplierId.value : null)
    email.value = ''
  }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Invitation failed' }
  finally { busy.value = false }
}
async function accept() {
  busy.value = true; error.value = ''; message.value = ''
  try {
    const joined = await api.acceptInvite(acceptToken.value.trim())
    message.value = `Joined as ${joined.role}. Select the organization to view its access.`
    acceptToken.value = ''
    organizations.value = await api.organizations()
  } catch (cause) { error.value = cause instanceof Error ? cause.message : 'Invitation could not be accepted' }
  finally { busy.value = false }
}
async function remove(member: Member) {
  if (!confirm(`Remove ${member.email} from the ${member.role} role?`)) return
  busy.value = true; error.value = ''
  try { await api.removeMember(selected.value, member.userId, member.role); await load() }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Member could not be removed' }
  finally { busy.value = false }
}
</script>
<template>
  <section class="workspace narrow"><div class="page-heading"><div><p class="eyebrow">Organization access</p><h1>Members and invitations</h1><p>Share access with named users and assign a scoped role.</p></div></div>
    <p v-if="error" class="error" role="alert">{{ error }}</p><p v-if="message" role="status">{{ message }}</p>
    <div class="panel"><h2>Accept an invitation</h2><form @submit.prevent="accept"><label>Invitation token <input v-model="acceptToken" required autocomplete="off" /></label><button class="button" :disabled="busy">Join organization</button></form></div>
    <div class="toolbar"><label>Organization <select v-model="selected"><option v-for="org in organizations" :key="org.id" :value="org.id">{{ org.name }}</option></select></label></div>
    <div v-if="isOwner" class="panel spaced">
      <h2>Invite a member</h2><p>The token is shown once. Share it privately with the invited account holder.</p>
      <form @submit.prevent="invite"><div class="form-grid"><label>Email <input v-model="email" type="email" required /></label><label>Role <select v-model="role"><option v-for="item in ['OWNER','PROCUREMENT_MANAGER','REQUESTER','APPROVER','FINANCE_OFFICER','RECEIVING_OFFICER','AUDITOR','SUPPLIER']" :key="item" :value="item">{{ item }}</option></select></label></div>
        <label v-if="role === 'SUPPLIER'">Supplier <select v-model="supplierId" required><option value="" disabled>Select supplier</option><option v-for="supplier in suppliers" :key="supplier.id" :value="supplier.id">{{ supplier.legalName }}</option></select></label>
        <button class="button" :disabled="busy">Create invitation</button></form>
      <div v-if="inviteToken" class="line-card"><p>Invitation expires {{ new Date(inviteToken.expiresAt).toLocaleString() }}.</p><label>One-time token <input :value="inviteToken.token" readonly @focus="($event.target as HTMLInputElement).select()" /></label></div>
      <h2>Active members</h2><div class="table-wrap"><table><thead><tr><th>Email</th><th>Role</th><th></th></tr></thead><tbody><tr v-for="member in members" :key="`${member.userId}-${member.role}`"><td>{{ member.email }}</td><td>{{ member.role }}</td><td><button class="text-button danger" :disabled="busy || (member.userId === auth.session?.userId && member.role === 'OWNER' && members.filter(item => item.role === 'OWNER').length === 1)" @click="remove(member)">Remove</button></td></tr></tbody></table></div></div>
  </section>
</template>
