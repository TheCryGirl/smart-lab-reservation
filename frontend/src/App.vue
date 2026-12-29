<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import {
  Bell,
  ShieldCheck,
  PanelLeftClose,
  PanelLeftOpen,
  ArrowUpRight,
  Boxes,
  CalendarDays,
  LibraryBig,
  CalendarCheck2,
  Mail,
  Users,
  Sheet,
  ChartNoAxesCombined,
  LogOut,
  Menu,
  X,
  TriangleAlert,
  CheckCircle2,
  Search,
  WandSparkles,
  Workflow,
} from '@lucide/vue'
import {
  user,
  catalog,
  roles,
  admin,
  api,
  ApiError,
  report,
  refreshCatalog,
  refreshMail,
  reset,
  notice,
  route,
  unread,
  weekday,
  today,
  moving,
  startingPoint,
  assistantDraft,
  suggestion,
  go,
  type User,
} from './core'
import LoginPanel from './LoginPanel.vue'
import Planner from './Planner.vue'
import Directory from './Directory.vue'
import Personal from './Personal.vue'
import People from './People.vue'
import Imports from './Imports.vue'
const Recommendations = defineAsyncComponent(() => import('./Recommendations.vue'))
const Simulation = defineAsyncComponent(() => import('./AllocationBoard.vue'))
const ReservationAssistant = defineAsyncComponent(() => import('./ReservationAssistant.vue'))
const Reports = defineAsyncComponent(() => import('./Reports.vue'))

const collapsed = ref(false)
const menuButton = ref<HTMLButtonElement>()
const closeButton = ref<HTMLButtonElement>()
const mobile = window.matchMedia('(max-width: 900px)')
function openMenu() {
  sidebar.value = true
  nextTick(() => closeButton.value?.focus())
}
function closeMenu() {
  if (!sidebar.value) return
  sidebar.value = false
  if (mobile.matches) nextTick(() => menuButton.value?.focus())
}
mobile.addEventListener('change', closeMenu)
onUnmounted(() => mobile.removeEventListener('change', closeMenu))

const ready = ref(false),
  sidebar = ref(false),
  failed = ref(false)
const nav = computed(() =>
  admin.value
    ? [
        { id: 'reports', label: '统计与明细', icon: ChartNoAxesCombined },
        { id: 'allocate', label: '调配推演', icon: Workflow },
        { id: 'week', label: '开放管理', icon: CalendarDays },
        { id: 'imports', label: '课表导入', icon: Sheet },
        { id: 'catalog', label: '资源管理', icon: LibraryBig },
        { id: 'users', label: '师生权限', icon: Users },
      ]
    : [
        { id: 'week', label: '预约周表', icon: CalendarDays },
        { id: 'assist', label: '时段推荐', icon: WandSparkles },
        { id: 'catalog', label: '资源检索', icon: Search },
        { id: 'bookings', label: '我的预约', icon: CalendarCheck2 },
        { id: 'messages', label: '站内信', icon: Mail },
      ],
)
const page = computed(() => nav.value.find((n) => n.id === route.value) ?? nav.value[0])
watch(page, (p) => {
  if (p.id !== 'week') suggestion.value = undefined
  if (p.id !== 'assist') {
    startingPoint.value = undefined
    assistantDraft.value = undefined
  }
  if (p.id !== 'week' && p.id !== 'assist') moving.value = undefined
  sidebar.value = false
  window.scrollTo(0, 0)
})
async function load() {
  failed.value = false
  ready.value = false
  try {
    user.value = await api<User>('/auth/me')
    await refreshCatalog()
    await refreshMail()
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) reset()
    else {
      failed.value = true
      report(e)
    }
  } finally {
    ready.value = true
  }
}
function showCatalog() {
  go('catalog')
  sidebar.value = false
}
watch(
  [user, page],
  ([current, currentPage]) => {
    if (!current) sidebar.value = false
    document.title = current ? currentPage.label + ' · 实验室智能预约平台' : '实验室智能预约平台'
  },
  { immediate: true },
)
async function logout() {
  try {
    await api('/auth/logout', {})
    reset()
  } catch (e) {
    report(e)
  }
}
onMounted(load)
const timer = window.setInterval(() => {
  if (!document.hidden) refreshMail().catch(() => {})
}, 10000)
onUnmounted(() => window.clearInterval(timer))
</script>
<template>
  <div v-if="!ready" class="center" role="status">
    <img src="/lab.svg" width="36" height="36" alt="" />正在加载实验室…
  </div>
  <div v-else-if="failed" class="center">
    <div>暂时无法加载，请检查连接。 <button @click="load">重试</button></div>
  </div>
  <LoginPanel v-else-if="!user" @login="load" />
  <div
    v-else
    class="shell"
    :class="{ condensed: collapsed, 'drawer-visible': sidebar }"
    @keydown.esc="closeMenu"
  >
    <div v-if="sidebar" class="shade" @click="closeMenu"></div>
    <aside id="workspace-nav" :class="{ show: sidebar }" aria-label="工作台导航">
      <div class="brand">
        <img src="/lab.svg" alt="" width="38" height="38" />
        <div class="nav-label"><strong>智能实验室</strong><small>河北工业大学</small></div>
        <button class="icon mobile" ref="closeButton" aria-label="关闭导航" @click="closeMenu">
          <X />
        </button>
      </div>
      <nav>
        <template v-for="(item, i) in nav" :key="item.id">
          <small v-if="i === 0 || i === (admin ? 2 : 3)" class="nav-section">{{
            admin ? (i === 0 ? '数据与调配' : '实验室管理') : i === 0 ? '预约服务' : '个人中心'
          }}</small>
          <a
            :href="'#' + item.id"
            :class="{ chosen: page.id === item.id }"
            :aria-current="page.id === item.id ? 'page' : undefined"
            :title="item.label"
            :aria-label="item.label"
            @click="sidebar = false"
          >
            <component :is="item.icon" /><span class="nav-label">{{ item.label }}</span>
            <b v-if="item.id === 'messages' && unread" class="count">{{
              unread > 99 ? '99+' : unread
            }}</b>
          </a>
        </template>
      </nav>
      <div class="rail-end">
        <button class="resource-summary nav-label" v-if="catalog.labs.length" @click="showCatalog">
          <span class="summary-label"><Boxes />实验资源<ArrowUpRight /></span>
          <span class="summary-count"
            ><span
              ><b>{{ catalog.labs.length }}</b> 实验室</span
            ><span
              ><b>{{ catalog.devices.length }}</b> 设备</span
            ></span
          >
        </button>
        <footer>
          <div class="avatar" :title="user.name">{{ user.name?.[0] }}</div>
          <div class="nav-label profile">
            <strong>{{ user.name }}</strong><small
              >{{ roles[user.role] }} · {{ user.username }}</small
            >
          </div>
          <button class="icon" title="退出登录" aria-label="退出登录" @click="logout">
            <LogOut />
          </button>
        </footer>
      </div>
    </aside>
    <main :inert="sidebar">
      <header class="row spread no-print app-bar">
        <div class="row bar-left">
          <button
            class="icon mobile"
            ref="menuButton"
            aria-label="导航菜单"
            aria-controls="workspace-nav"
            :aria-expanded="sidebar"
            @click="openMenu"
          >
            <Menu />
          </button>
          <button
            class="icon desktop"
            :aria-label="collapsed ? '展开导航' : '收起导航'"
            :title="collapsed ? '展开导航' : '收起导航'"
            aria-controls="workspace-nav"
            :aria-expanded="!collapsed"
            @click="collapsed = !collapsed"
          >
            <component :is="collapsed ? PanelLeftOpen : PanelLeftClose" />
          </button>
          <span class="bar-divider"></span>
          <span class="bar-name">{{ admin ? '管理工作台' : '预约工作台' }}</span>
          <strong class="mobile-name">智能实验室</strong>
        </div>
        <div class="row bar-tools">
          <span class="bar-date"
            ><CalendarDays />{{ today().replace('-', ' 年 ').replace('-', ' 月 ') }} 日&emsp;{{
              weekday(today())
            }}</span
          >
          <button
            v-if="!admin"
            class="icon inbox-open"
            title="站内信"
            aria-label="站内信"
            @click="go('messages')"
          >
            <Bell /><i v-if="unread" class="dot"></i>
          </button>
          <ReservationAssistant v-if="!admin" :key="user.id" />
          <span class="admin-label" v-else><ShieldCheck />管理员</span>
        </div>
      </header>
      <article :class="'screen-' + page.id">
        <Planner v-if="page.id === 'week'" />
        <Recommendations v-if="page.id === 'assist' && !admin" />
        <Simulation v-if="page.id === 'allocate' && admin" />
        <Directory v-if="page.id === 'catalog'" />
        <Personal
          v-if="page.id === 'bookings' || page.id === 'messages'"
          :key="page.id"
          :mail="page.id === 'messages'"
        />
        <People v-if="page.id === 'users'" />
        <Imports v-if="page.id === 'imports'" />
        <Reports v-if="page.id === 'reports'" />
      </article>
    </main>
  </div>
  <div v-if="notice" class="toast" :class="{ danger: notice.error }" role="alert">
    <component :is="notice.error ? TriangleAlert : CheckCircle2" />{{ notice.text
    }}<button class="icon" aria-label="关闭提示" @click="notice = undefined"><X /></button>
  </div>
</template>
