<script setup lang="ts">
import { useRouter } from 'vue-router'
import { api } from './api'
import { auth, setSession } from './session'

const router = useRouter()
async function logout() {
  try { await api.logout() } finally { setSession(null); await router.push('/') }
}
</script>

<template>
  <div class="app-shell">
    <header class="site-header">
      <RouterLink class="brand" to="/">ProcureAgent <span>AI</span></RouterLink>
      <nav aria-label="Main navigation">
        <RouterLink v-if="auth.session" to="/dashboard">Dashboard</RouterLink>
        <RouterLink v-if="auth.session" to="/requisitions/new">New requisition</RouterLink>
        <RouterLink v-if="auth.session" to="/suppliers">Suppliers</RouterLink>
        <RouterLink v-if="auth.session" to="/members">Members</RouterLink>
        <RouterLink v-if="auth.session" to="/invoices">Invoices</RouterLink>
        <RouterLink v-if="!auth.session" to="/login">Log in</RouterLink>
        <RouterLink v-if="!auth.session" class="nav-cta" to="/register">Get started</RouterLink>
        <button v-if="auth.session" class="text-button" @click="logout">Log out</button>
      </nav>
    </header>
    <main><RouterView /></main>
    <footer>ProcureAgent AI · Procurement decisions with a clear audit trail</footer>
  </div>
</template>
