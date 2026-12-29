<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RotateCw, Inbox, Plus, Mail, MailOpen, Clock3, CalendarDays, RotateCcw } from '@lucide/vue'
import {
  api,
  user,
  report,
  toast,
  refreshMail,
  messages,
  unread,
  kinds,
  stamp,
  openWeek,
  deviceName,
  labName,
  slotText,
  clockRange,
  weekday,
  statuses,
  go,
  type Booking,
  type HistoryItem,
  type Message,
} from './core'
import Modal from './Modal.vue'
const props = defineProps<{ mail: boolean }>()
const orders = ref<Booking[]>([]),
  events = ref<HistoryItem[]>([]),
  target = ref<Booking>()
const filter = ref(''),
  date = ref(''),
  number = ref(''),
  cancel = ref(false),
  busy = ref(false),
  loading = ref(false)
const visibleMail = computed(() =>
  messages.value.filter((m) => !filter.value || (m.is_read ? 'read' : 'unread') === filter.value),
)
const visibleOrders = computed(() =>
  orders.value.filter(
    (b) =>
      (!filter.value || filter.value === b.status) &&
      (!date.value || date.value === b.day) &&
      String(b.id).includes(number.value),
  ),
)
async function refresh() {
  loading.value = true
  try {
    if (props.mail) await refreshMail()
    else orders.value = await api<Booking[]>('/bookings')
  } catch (e) {
    report(e)
  } finally {
    loading.value = false
  }
}
async function read(m: Message) {
  try {
    await api('/messages/' + m.id + '/read', {})
    m.is_read = true
  } catch (e) {
    report(e)
  }
}
async function history(b: Booking) {
  try {
    events.value = await api<HistoryItem[]>('/bookings/' + b.id + '/events')
    cancel.value = false
    target.value = b
  } catch (e) {
    report(e)
  }
}
async function cancelOrder() {
  const b = target.value
  if (!b || busy.value) return
  busy.value = true
  try {
    await api('/bookings/' + b.id + '/cancel', { version: b.version })
    toast('预约已取消，节次已释放')
    refreshMail().catch(report)
  } catch (e) {
    report(e)
  } finally {
    busy.value = false
    target.value = undefined
    await refresh()
  }
}
onMounted(refresh)
function resetFilters() {
  filter.value = ''
  date.value = ''
  number.value = ''
}
function askCancel(b: Booking) {
  target.value = b
  cancel.value = true
}
</script>
<template>
  <div class="title row spread personal-title">
    <div>
      <h1>{{ mail ? '站内信' : '我的预约' }}</h1>
      <p>
        {{
          mail
            ? '共 ' + messages.length + ' 条消息，' + unread + ' 条未读'
            : '在预约开始前可以改期或取消，历史变更会保留在记录中。'
        }}
      </p>
    </div>
    <button v-if="!mail" class="primary" @click="go('week')"><Plus />新建预约</button>
  </div>
  <section class="panel personal-panel">
    <div :class="['toolbar', { 'order-filter': !mail }]">
      <label v-if="mail"
        >阅读状态<select v-model="filter">
          <option value="">全部消息</option>
          <option value="unread">未读</option>
          <option value="read">已读</option>
        </select></label
      >
      <template v-else>
        <label
          >预约状态<select v-model="filter">
            <option value="">全部状态</option>
            <option v-for="(v, k) of statuses" :key="k" :value="k">{{ v }}</option>
          </select></label
        >
        <label>预约日期<input v-model="date" type="date" /></label>
        <label
          >预约单号<input v-model.trim="number" inputmode="numeric" placeholder="输入单号"
        /></label>
      </template>
      <div class="row filter-actions">
        <button @click="resetFilters"><RotateCcw />重置</button>
        <button class="icon" aria-label="刷新" title="刷新" @click="refresh">
          <RotateCw :class="{ rotating: loading }" />
        </button>
      </div>
    </div>
    <p v-if="loading" class="empty" role="status">正在加载…</p>
    <template v-else-if="mail">
      <div
        v-for="m in visibleMail"
        :key="m.id"
        class="item row mail-entry"
        :class="{ unread: !m.is_read }"
      >
        <div class="tile-icon"><component :is="m.is_read ? MailOpen : Mail" /></div>
        <div class="grow">
          <div class="row wrap mail-subject">
            <strong>{{ kinds[m.kind] }}</strong><small>{{ stamp(m.created_at) }}</small>
          </div>
          <p>{{ m.body }}</p>
        </div>
        <span v-if="m.is_read" class="dim read-marker">已读</span>
        <button v-else class="link" @click="read(m)">标为已读</button>
      </div>
      <div v-if="!visibleMail.length" class="empty empty-stack">
        <Inbox /><span>{{
          filter === 'unread' ? '没有未读消息' : filter ? '暂无已读消息' : '还没有站内信'
        }}</span>
        <button v-if="filter" class="link" @click="resetFilters">查看全部消息</button>
        <small v-else>预约、改期和取消的通知会显示在这里。</small>
      </div>
    </template>
    <template v-else>
      <div
        v-for="b in visibleOrders"
        :key="b.id"
        class="item row order-entry"
        :class="{ inactive: b.status !== 'ACTIVE' }"
      >
        <div class="date-stamp" aria-hidden="true">
          <b>{{ b.day.slice(8) }}</b><span>{{ weekday(b.day) }}</span>
        </div>
        <div class="stack tight grow">
          <small
            >预约单 #{{ b.id }}&emsp;<span :class="['tag', b.status]">{{
              statuses[b.status]
            }}</span></small
          >
          <strong>{{ labName(b.lab_id) }} / {{ deviceName(b.device_id) }}</strong>
          <div class="row wrap time-line">
            <span><CalendarDays />{{ b.day }}</span>
            <span><Clock3 />{{ clockRange(b) }} · {{ slotText(b) }}</span>
          </div>
        </div>
        <div class="row compact history-actions">
          <button @click="history(b)">变更记录</button>
          <template v-if="b.editable">
            <button v-if="user?.can_book" @click="openWeek(b.lab_id, b.device_id || 0, b)">
              改期
            </button>
            <button class="danger" @click="askCancel(b)">取消预约</button>
          </template>
        </div>
      </div>
      <div v-if="!visibleOrders.length" class="empty empty-stack">
        <CalendarDays />
        <template v-if="date || number || filter"
          ><span>没有符合条件的预约</span
          ><button class="link" @click="resetFilters">重置条件</button></template
        >
        <template v-else
          ><span>还没有预约记录</span
          ><button class="link" @click="go('week')">去预约周表</button></template
        >
      </div>
    </template>
  </section>
  <Modal
    v-if="target"
    :title="'预约单 #' + target.id + (cancel ? ' · 取消确认' : ' · 变更记录')"
    @close="!busy && (target = undefined)"
  >
    <div class="info">
      {{ labName(target.lab_id) }} / {{ deviceName(target.device_id) }}<br />{{
        target.day
      }}&emsp;{{ slotText(target) }} · {{ clockRange(target) }}
    </div>
    <template v-if="cancel">
      <p>取消后将释放全部节次，确认取消本次预约？</p>
      <div class="row end">
        <button :disabled="busy" @click="target = undefined">保留预约</button
        ><button class="danger" :disabled="busy" @click="cancelOrder">确认取消</button>
      </div>
    </template>
    <div v-for="e in events" v-else :key="e.id" class="item">
      <strong
        >{{ kinds[e.kind] }}&emsp;<small>{{ stamp(e.created_at) }}</small></strong
      >
      <p>{{ e.body }}</p>
    </div>
  </Modal>
</template>
