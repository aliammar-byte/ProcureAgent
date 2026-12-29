import { reactive } from 'vue'

export interface Session {
  token: string
  userId: string
  organizationId: string
  expiresAt: string
}

function readSession(): Session | null {
  const value = sessionStorage.getItem('procureagent-session')
  if (!value) return null
  try {
    const session = JSON.parse(value) as Session
    return Date.parse(session.expiresAt) > Date.now() ? session : null
  } catch {
    return null
  }
}

export const auth = reactive<{ session: Session | null }>({ session: readSession() })

export function setSession(session: Session | null): void {
  auth.session = session
  if (session) sessionStorage.setItem('procureagent-session', JSON.stringify(session))
  else sessionStorage.removeItem('procureagent-session')
}
