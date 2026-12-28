<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ChevronLeft, ChevronRight, RotateCw, Search, CalendarRange } from '@lucide/vue'
import {
  user,
  api,
  admin,
  catalog,
  deviceName,
  labName,
  moving,
  resource,
  go,
  today,
  addDay,
  weekday,
  times,
  slotText,
  query,
  report,
  toast,
  refreshMail,
  ApiError,
  reset,
  type User,
} from './core'
import Modal from './Modal.vue'
const states = {
  FREE: '可约',
  BOOKED: '已约',
  COURSE: '课程',
  DISABLED: '停用',
  CLOSED: '未开放',
  PAST: '已过',
}
type Cell = { slot: number; day: string; state: keyof typeof states; reason: string }
const cells = ref<Record<string, Cell>>({})
const start = ref(moving.value?.day ?? today())
const days = computed(() => Array.from({ length: 7 }, (_, i) => addDay(start.value || today(), i)))
const devices = computed(() => catalog.value.devices.filter((d) => d.lab_id === resource.lab))
const picked = ref<{ day: string; start_slot: number; end_slot: number }>()
const busy = ref(false),
  loading = ref(false),
  problem = ref(''),
  confirming = ref(false),
  opening = ref(true)
let serial = 0
// 连续切换周次或设备时，先发出的请求可能在后面才返回。
async function load() {
  const current = ++serial
  picked.value = undefined
  cells.value = {}
  problem.value = ''
  if (!resource.lab || !start.value) {
    loading.value = false
    return
  }
  loading.value = true
  try {
    const account = user.value?.id
    const [data, session] = await Promise.all([
      api<Cell[]>(
        query('/week', { lab_id: resource.lab, device_id: resource.device, start: start.value }),
      ),
      api<User>('/auth/me'),
    ])
    if (current !== serial || account !== user.value?.id) return
    if (session.id !== account) {
      reset()
      return
    }
    // 管理员修改预约权限后，重新加载周表就能得到当前权限。
    user.value = session
    cells.value = Object.fromEntries(data.map((c) => [c.day + c.slot, c]))
  } catch (e) {
    if (current === serial) {
      if (e instanceof ApiError && e.status === 401) reset()
      problem.value = '周表未能加载，请重试。'
      report(e)
    }
  } finally {
    if (current === serial) loading.value = false
  }
}
watch(() => [resource.lab, resource.device, start.value], load, { immediate: true })
function selected(day: string, slot: number) {
  const s = picked.value
  return !!s && s.day === day && s.start_slot <= slot && slot <= s.end_slot
}
function own(day: string, slot: number) {
  const b = moving.value
  return b && b.day === day && slot >= b.start_slot && slot <= b.end_slot
}
function can(day: string, slot: number) {
  const c = cells.value[day + slot]
  return !!c && c.state !== 'PAST' && (admin.value || c.state === 'FREE' || own(day, slot))
}
function choose(day: string, slot: number) {
  if (!can(day, slot)) {
    toast(cells.value[day + slot]?.reason || '当前节次不可预约', true)
    return
  }
  const s = picked.value
  if (s?.day === day && s.start_slot === s.end_slot && s.start_slot !== slot) {
    const a = Math.min(s.start_slot, slot),
      b = Math.max(s.start_slot, slot)
    for (let i = a; i <= b; i++)
      if (!can(day, i)) {
        toast(
          '第 ' + i + ' 节不可连续选择，' + (cells.value[day + i]?.reason || '时段不可用'),
          true,
        )
        return
      }
    picked.value = { day, start_slot: a, end_slot: b }
  } else picked.value = { day, start_slot: slot, end_slot: slot }
}
async function submit() {
  if (!picked.value || busy.value) return
  busy.value = true
  const b = moving.value
  const body = { lab_id: resource.lab, device_id: resource.device, ...picked.value }
  try {
    if (admin.value) await api('/admin/availability', { ...body, is_open: opening.value })
    else if (b) await api('/bookings/' + b.id + '/move', { ...picked.value, version: b.version })
    else await api('/bookings', body)
    confirming.value = false
    toast(admin.value ? '开放安排已更新' : b ? '改期成功' : '预约成功，已发送站内信')
    if (admin.value) await load()
    else {
      moving.value = undefined
      go('bookings')
      refreshMail().catch(report)
    }
  } catch (e) {
    confirming.value = false
    await load()
    problem.value = e instanceof ApiError ? e.message : '提交状态未知，请先核对记录，避免重复提交。'
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="row spread wrap title">
    <div>
      <h1>{{ admin ? '开放管理' : moving ? '预约改期' : '预约周表' }}</h1>
      <p v-if="moving">
        原预约 #{{ moving.id }}&emsp;{{ moving.day }}&emsp;{{ slotText(moving) }}，改期仅更换时段。
      </p>
      <p v-else>
        {{
          admin
            ? '选择房间或设备，按节次调整开放状态。'
            : '选择整间实验室或一台设备，再点选同一天的起止节次。'
        }}
      </p>
    </div>
    <button v-if="moving" @click="go('bookings')">放弃改期</button>
    <button v-else @click="go('catalog')">
      <Search />{{ admin ? '维护资源' : '查找资源与资料' }}
    </button>
  </div>
  <section class="panel">
    <div class="toolbar">
      <label
        >实验室<select
          v-model.number="resource.lab"
          :disabled="!!moving"
          @change="resource.device = 0"
        >
          <option v-for="r in catalog.labs" :key="r.id" :value="r.id">
            {{ r.code }} · {{ r.name }}
          </option>
        </select></label
      >
      <label
        >预约对象<select v-model.number="resource.device" :disabled="!!moving">
          <option :value="0">整间实验室</option>
          <option v-for="d in devices" :key="d.id" :value="d.id">
            {{ d.code }} · {{ d.name }}
          </option>
        </select></label
      >
      <label
        >起始日期<input
          type="date"
          :value="start"
          @change="start = ($event.target as HTMLInputElement).value || today()"
      /></label>
      <div class="row compact">
        <button class="icon" aria-label="上一周" @click="start = addDay(start, -7)">
          <ChevronLeft />
        </button>
        <button @click="start = today()">今天</button>
        <button class="icon" aria-label="下一周" @click="start = addDay(start, 7)">
          <ChevronRight />
        </button>
        <button class="icon" aria-label="刷新周表" @click="load"><RotateCw /></button>
      </div>
    </div>
    <div v-if="problem" role="alert" class="warning">{{ problem }}</div>
    <div v-if="!admin && !user?.can_book" class="warning">当前账号仅可浏览，预约权限未开启。</div>
    <div class="scroll">
      <table class="week">
        <thead>
          <tr>
            <th>节次</th>
            <th v-for="day in days" :key="day" :class="{ now: day === today() }">
              {{ day === today() ? '今天' : weekday(day) }}
              <small>{{ day.slice(5).replace('-', '/') }}</small>
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(time, i) in times" :key="time">
            <th>
              {{ i + 1 }} <small>{{ time }}</small>
            </th>
            <td v-for="day in days" :key="day">
              <button
                v-if="cells[day + (i + 1)]"
                :class="[
                  cells[day + (i + 1)].state,
                  { picked: selected(day, i + 1), own: own(day, i + 1) },
                ]"
                :title="cells[day + (i + 1)].reason"
                :aria-label="day + ' 第' + (i + 1) + '节 ' + states[cells[day + (i + 1)].state]"
                :aria-pressed="selected(day, i + 1)"
                @click="choose(day, i + 1)"
              >
                {{
                  selected(day, i + 1)
                    ? '已选'
                    : own(day, i + 1)
                      ? '原时段'
                      : states[cells[day + (i + 1)].state]
                }}</button><span v-else>{{ loading ? '…' : '—' }}</span>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <div class="row spread wrap pickbar">
      <div class="row">
        <CalendarRange />
        <div>
          <strong>{{
            picked ? picked.day + '&emsp;' + slotText(picked) : '未选择时段'
          }}</strong><small
            >{{ labName(resource.lab) }}&emsp;/&emsp;{{ deviceName(resource.device) }}</small
          >
        </div>
      </div>
      <div class="row wrap">
        <button v-if="picked" class="link" @click="picked = undefined">清除</button>
        <select v-if="admin" v-model="opening" aria-label="设置状态">
          <option :value="true">{{ resource.device ? '恢复设备' : '开放预约' }}</option>
          <option :value="false">{{ resource.device ? '停用设备' : '关闭预约' }}</option>
        </select>
        <button
          class="primary"
          :disabled="!picked || (!admin && !user?.can_book) || busy"
          @click="confirming = true"
        >
          {{ admin ? '调整开放状态' : moving ? '确认改期' : '确认预约' }}
        </button>
      </div>
    </div>
  </section>
  <p class="footnote">
    {{
      admin
        ? '若调整影响已生效预约或课程，系统将拦截并提示。'
        : '点击首节与末节可多选，再次点选可重新选择。提交时会重新核对全部节次。'
    }}&emsp;时间均为北京时间。
  </p>
  <Modal
    v-if="confirming && picked"
    :title="admin ? '确认状态调整' : moving ? '确认新时段' : '确认预约信息'"
    @close="!busy && (confirming = false)"
  >
    <div class="info stack">
      <strong>{{ labName(resource.lab) }}</strong><span>{{ deviceName(resource.device) }}</span
      ><span>{{ picked.day }}&emsp;{{ weekday(picked.day) }}&emsp;{{ slotText(picked) }}</span
      ><b v-if="admin">{{ opening ? '开放或恢复' : '关闭或停用' }}</b>
    </div>
    <p>
      {{
        admin
          ? '系统将检查受影响的记录，存在冲突时保留原安排。'
          : moving
            ? '改期失败时，原预约将保留。'
            : '提交时系统将重新检查所选资源是否可用。'
      }}
    </p>
    <div class="row end">
      <button :disabled="busy" @click="confirming = false">返回</button
      ><button :disabled="busy" class="primary" @click="submit">
        {{ busy ? '提交中…' : '确认提交' }}
      </button>
    </div>
  </Modal>
</template>
