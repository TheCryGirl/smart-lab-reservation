<script setup lang="ts">
import { computed, defineAsyncComponent, onMounted, onUnmounted, ref, watch } from 'vue'
import {
  FlaskConical,
  CalendarDays,
  LibraryBig,
  CalendarCheck2,
  Mail,
  Users,
  Sheet,
  ChartNoAxesCombined,
  LogOut,
  ChevronRight,
  Menu,
  X,
  TriangleAlert,
  CheckCircle2,
  Search,
} from '@lucide/vue'
import {
  user,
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
  go,
  type User,
} from './core'
import LoginPanel from './LoginPanel.vue'
import Planner from './Planner.vue'
import Directory from './Directory.vue'
import Personal from './Personal.vue'
import People from './People.vue'
import Imports from './Imports.vue'
const Reports = defineAsyncComponent(() => import('./Reports.vue'))

const ready = ref(false),
  sidebar = ref(false),
  failed = ref(false)
const nav = computed(() =>
  admin.value
    ? [
        { id: 'reports', label: '统计与明细', icon: ChartNoAxesCombined },
        { id: 'week', label: '开放管理', icon: CalendarDays },
        { id: 'imports', label: '课表导入', icon: Sheet },
        { id: 'catalog', label: '资源管理', icon: LibraryBig },
        { id: 'users', label: '师生权限', icon: Users },
      ]
    : [
        { id: 'week', label: '预约周表', icon: CalendarDays },
        { id: 'catalog', label: '资源检索', icon: Search },
        { id: 'bookings', label: '我的预约', icon: CalendarCheck2 },
        { id: 'messages', label: '站内信', icon: Mail },
      ],
)
const page = computed(() => nav.value.find((n) => n.id === route.value) ?? nav.value[0])
watch(page, (p) => {
  if (p.id !== 'week') moving.value = undefined
  sidebar.value = false
  document.title = p.label + ' · 实验室智能预约平台'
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
  <div v-if="!ready" class="center">正在加载实验室…</div>
  <div v-else-if="failed" class="center">
    <div>暂时无法加载，请检查连接。 <button @click="load">重试</button></div>
  </div>
  <LoginPanel v-else-if="!user" @login="load" />
  <div v-else class="shell">
    <div v-if="sidebar" class="shade" @click="sidebar = false"></div>
    <aside :class="{ show: sidebar }">
      <div class="brand">
        <span class="mark"><FlaskConical /></span> 智能实验室
      </div>
      <small>{{ admin ? '管理工作台' : '预约工作台' }}</small>
      <nav>
        <a
          v-for="item in nav"
          :key="item.id"
          :href="'#' + item.id"
          :class="{ chosen: page.id === item.id }"
          @click="sidebar = false"
        >
          <component :is="item.icon" />{{ item.label }}
          <b v-if="item.id === 'messages' && unread" class="count">{{ unread }}</b>
        </a>
      </nav>
      <footer>
        <div class="avatar">{{ user.name?.[0] }}</div>
        <div>
          <strong>{{ user.name }}</strong><small
            >{{ roles[user.role] }} · {{ user.username }}</small
          >
        </div>
        <button class="icon" title="退出登录" aria-label="退出登录" @click="logout">
          <LogOut />
        </button>
      </footer>
    </aside>
    <main>
      <header class="row spread no-print">
        <div class="row">
          <button class="icon mobile" aria-label="导航菜单" @click="sidebar = true"><Menu /></button
          ><span class="crumb">实验室智能预约平台</span><ChevronRight class="crumb" /><strong>{{
            page.label
          }}</strong>
        </div>
        <div class="row">
          <span class="dim">{{ today() }}&emsp;{{ weekday(today()) }}</span
          ><button
            v-if="!admin"
            class="icon"
            title="站内信"
            aria-label="站内信"
            @click="go('messages')"
          >
            <Mail /><i v-if="unread" class="dot"></i>
          </button>
        </div>
      </header>
      <article>
        <Planner v-if="page.id === 'week'" />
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
