<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '../api'
import { setSession } from '../session'

const router = useRouter()
const form = reactive({ email: '', password: '', organizationName: '', baseCurrency: 'USD', timezone: 'UTC' })
const error = ref('')
const loading = ref(false)
async function submit() {
  error.value = ''; loading.value = true
  try { setSession(await api.register(form)); await router.push('/dashboard') }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Registration failed' }
  finally { loading.value = false }
}
</script>
<template>
  <section class="form-page"><div class="form-card">
    <p class="eyebrow">New workspace</p><h1>Create an account</h1>
    <form @submit.prevent="submit">
      <label>Work email <input v-model="form.email" type="email" autocomplete="email" required /></label>
      <label>Password <input v-model="form.password" type="password" minlength="12" maxlength="128" autocomplete="new-password" required /></label>
      <label>Organization name <input v-model="form.organizationName" maxlength="160" required /></label>
      <div class="form-grid"><label>Base currency <input v-model="form.baseCurrency" pattern="[A-Z]{3}" maxlength="3" required /></label>
      <label>Timezone <input v-model="form.timezone" required /></label></div>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <button class="button" :disabled="loading">{{ loading ? 'Creating…' : 'Create workspace' }}</button>
    </form>
    <p>Already have an account? <RouterLink to="/login">Log in</RouterLink></p>
  </div></section>
</template>
