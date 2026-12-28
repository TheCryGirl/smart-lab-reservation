<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RotateCw, Inbox } from '@lucide/vue'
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
  <div class="title row spread">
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
    <button v-if="!mail" class="primary" @click="go('week')">新建预约</button>
  </div>
  <section class="panel">
    <div class="toolbar">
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
      <button @click="resetFilters">重置</button>
      <button class="icon" aria-label="刷新" @click="refresh"><RotateCw /></button>
    </div>
    <p v-if="loading" class="empty">正在加载…</p>
    <template v-else-if="mail">
      <div v-for="m in visibleMail" :key="m.id" class="item row spread wrap">
        <div>
          <strong :class="{ muted: m.is_read }"
            >{{ kinds[m.kind] }}&emsp;<small>{{ stamp(m.created_at) }}</small></strong
          >
          <p>{{ m.body }}</p>
        </div>
        <span v-if="m.is_read" class="dim">已读</span
        ><button v-else @click="read(m)">标为已读</button>
      </div>
      <div v-if="!visibleMail.length" class="empty"><Inbox /> 暂无匹配消息</div>
    </template>
    <template v-else>
      <div v-for="b in visibleOrders" :key="b.id" class="item row spread wrap">
        <div class="stack tight">
          <small
            >预约单 #{{ b.id }}&emsp;<span :class="['tag', b.status]">{{
              statuses[b.status]
            }}</span></small
          >
          <strong>{{ labName(b.lab_id) }}&emsp;/&emsp;{{ deviceName(b.device_id) }}</strong>
          <span>{{ b.day }}&emsp;{{ slotText(b) }}</span>
        </div>
        <div class="row compact">
          <button @click="history(b)">变更记录</button>
          <template v-if="b.editable">
            <button v-if="user?.can_book" @click="openWeek(b.lab_id, b.device_id || 0, b)">
              改期
            </button>
            <button class="danger" @click="askCancel(b)">取消预约</button>
          </template>
        </div>
      </div>
      <div v-if="!visibleOrders.length" class="empty"><Inbox /> 暂无匹配预约</div>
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
      }}&emsp;{{ slotText(target) }}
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
