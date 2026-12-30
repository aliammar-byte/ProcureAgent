import { createRouter, createWebHistory } from 'vue-router'
import { auth } from './session'
import Landing from './views/Landing.vue'
import Login from './views/Login.vue'
import Register from './views/Register.vue'
import Dashboard from './views/Dashboard.vue'
import RequisitionCreate from './views/RequisitionCreate.vue'
import RequisitionDetail from './views/RequisitionDetail.vue'
import SupplierList from './views/SupplierList.vue'
import SupplierDetail from './views/SupplierDetail.vue'
import Members from './views/Members.vue'
import InvoiceWorkspace from './views/InvoiceWorkspace.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', component: Landing },
    { path: '/login', component: Login },
    { path: '/register', component: Register },
    { path: '/dashboard', component: Dashboard, meta: { requiresAuth: true } },
    { path: '/requisitions/new', component: RequisitionCreate, meta: { requiresAuth: true } },
    { path: '/requisitions/:id', component: RequisitionDetail, meta: { requiresAuth: true } },
    { path: '/suppliers', component: SupplierList, meta: { requiresAuth: true } },
    { path: '/suppliers/:id', component: SupplierDetail, meta: { requiresAuth: true } },
    { path: '/members', component: Members, meta: { requiresAuth: true } },
    { path: '/invoices', component: InvoiceWorkspace, meta: { requiresAuth: true } },
  ],
})

router.beforeEach(to => {
  if (to.meta.requiresAuth && !auth.session) return '/login'
})

export default router
