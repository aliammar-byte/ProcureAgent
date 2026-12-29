<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '../api'
import { setSession } from '../session'

const router = useRouter()
const email = ref('')
const password = ref('')
const error = ref('')
const loading = ref(false)
async function submit() {
  error.value = ''; loading.value = true
  try {
    setSession(await api.login({ email: email.value, password: password.value }))
    await router.push('/dashboard')
  } catch (cause) { error.value = cause instanceof Error ? cause.message : 'Login failed' }
  finally { loading.value = false }
}
</script>
<template>
  <section class="form-page"><div class="form-card">
    <p class="eyebrow">Welcome back</p><h1>Log in</h1><p>Access your procurement workspace.</p>
    <form @submit.prevent="submit">
      <label>Email <input v-model="email" type="email" autocomplete="email" required /></label>
      <label>Password <input v-model="password" type="password" autocomplete="current-password" required /></label>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <button class="button" :disabled="loading">{{ loading ? 'Signing in…' : 'Log in' }}</button>
    </form>
    <p>New here? <RouterLink to="/register">Create an account</RouterLink></p>
  </div></section>
</template>
