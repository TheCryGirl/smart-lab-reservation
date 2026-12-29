<script setup lang="ts">
import { computed, ref, watch, onUnmounted } from 'vue'
import {
  ChevronLeft,
  ChevronRight,
  RotateCw,
  Search,
  CalendarRange,
  Columns3,
  Rows3,
  Check,
  Info,
  WandSparkles,
} from '@lucide/vue'
import {
  user,
  api,
  admin,
  catalog,
  deviceName,
  labName,
  moving,
  startingPoint,
  suggestion,
  resource,
  go,
  today,
  addDay,
  weekday,
  times,
  finish,
  clockRange,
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
const start = ref(suggestion.value?.day ?? moving.value?.day ?? today())
const blocked = ref<{ day: string; start_slot: number; end_slot: number }>()
const proposed = ref(false)
function assist() {
  startingPoint.value =
    blocked.value ??
    picked.value ??
    (moving.value
      ? {
          day: moving.value.day,
          start_slot: moving.value.start_slot,
          end_slot: moving.value.end_slot,
        }
      : undefined)
  go('assist')
}
const days = computed(() => Array.from({ length: 7 }, (_, i) => addDay(start.value || today(), i)))
const devices = computed(() => catalog.value.devices.filter((d) => d.lab_id === resource.lab))
const picked = ref<{ day: string; start_slot: number; end_slot: number }>()
const busy = ref(false),
  loading = ref(false),
  problem = ref(''),
  confirming = ref(false),
  opening = ref(true)
const compact = window.matchMedia('(max-width: 760px)')
const narrow = ref(compact.matches)
const singleDay = ref(false)
const daily = computed(() => narrow.value || singleDay.value)
const focusDay = ref(start.value)
const shownDays = computed(() => (daily.value ? [focusDay.value] : days.value))
const hovering = ref<{ day: string; slot: number }>()
const preview = computed(() => {
  const hover = hovering.value,
    first = picked.value
  if (
    !hover ||
    !first ||
    first.day !== hover.day ||
    first.start_slot !== first.end_slot ||
    first.start_slot === hover.slot
  )
    return
  const a = Math.min(first.start_slot, hover.slot),
    b = Math.max(first.start_slot, hover.slot)
  for (let i = a; i <= b; i++) if (!can(first.day, i)) return
  return { day: first.day, a, b }
})
function resizePlanner() {
  narrow.value = compact.matches
  hovering.value = undefined
}
compact.addEventListener('change', resizePlanner)
onUnmounted(() => compact.removeEventListener('change', resizePlanner))
function setFocus(day: string) {
  if (day === focusDay.value) return
  clearChoice()
  focusDay.value = day
}
function goToday() {
  start.value = today()
  setFocus(start.value)
}
watch(start, (day) => {
  focusDay.value = day
})
watch(picked, (s) => {
  if (s) focusDay.value = s.day
})
function freeCount(day: string) {
  return times.value.filter((_, i) => cells.value[day + (i + 1)]?.state === 'FREE').length
}
function showRange(event: PointerEvent, day: string, slot: number) {
  if (event.pointerType === 'mouse') hovering.value = { day, slot }
}
let serial = 0
// 连续切换周次或设备时，先发出的请求可能在后面才返回。
async function load() {
  const current = ++serial
  hovering.value = undefined
  picked.value = undefined
  blocked.value = undefined
  proposed.value = false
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
    const pick = suggestion.value
    suggestion.value = undefined
    if (
      pick &&
      pick.lab_id === resource.lab &&
      pick.device_id === resource.device &&
      pick.day === start.value
    ) {
      let available = session.can_book
      for (let i = pick.start_slot; i <= pick.end_slot; i++)
        available = available && can(pick.day, i)
      if (available) {
        picked.value = { day: pick.day, start_slot: pick.start_slot, end_slot: pick.end_slot }
        proposed.value = true
      } else {
        blocked.value = pick
        problem.value = '建议时段已不可用，请重新查找。没有提交预约。'
      }
    }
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
  return !!b && b.day === day && slot >= b.start_slot && slot <= b.end_slot
}
function can(day: string, slot: number) {
  const c = cells.value[day + slot]
  return !!c && c.state !== 'PAST' && (admin.value || c.state === 'FREE' || own(day, slot))
}
function clearChoice() {
  picked.value = undefined
  blocked.value = undefined
  problem.value = ''
  proposed.value = false
}
function choose(day: string, slot: number) {
  focusDay.value = day
  hovering.value = undefined
  proposed.value = false
  blocked.value = undefined
  problem.value = ''
  if (!can(day, slot)) {
    if (!admin.value && user.value?.can_book && day >= today() && day <= addDay(today(), 27)) {
      picked.value = undefined
      blocked.value = { day, start_slot: slot, end_slot: slot }
      problem.value = '第 ' + slot + ' 节' + (cells.value[day + slot]?.reason ?? '不可预约')
      return
    }
    toast(cells.value[day + slot]?.reason || '当前节次不可预约', true)
    return
  }
  const s = picked.value
  if (s?.day === day && s.start_slot === s.end_slot && s.start_slot !== slot) {
    const a = Math.min(s.start_slot, slot),
      b = Math.max(s.start_slot, slot)
    for (let i = a; i <= b; i++)
      if (!can(day, i)) {
        if (!admin.value && user.value?.can_book) {
          picked.value = undefined
          blocked.value = { day, start_slot: a, end_slot: b }
          problem.value = '第 ' + i + ' 节' + (cells.value[day + i]?.reason ?? '不可预约')
          return
        }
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
    if (!admin.value && e instanceof ApiError && e.status === 409) blocked.value = body
    problem.value = e instanceof ApiError ? e.message : '提交状态未知，请先核对记录，避免重复提交。'
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="row spread wrap title planner-title">
    <div>
      <h1>{{ admin ? '开放管理' : moving ? '预约改期' : '预约周表' }}</h1>
      <p class="moving-info" v-if="moving">
        原预约 #{{ moving.id }}&emsp;{{ moving.day }}&emsp;{{ slotText(moving) }}，改期仅更换时段。
      </p>
      <p v-else>
        {{
          admin
            ? '选择房间或设备，按节次调整开放状态。'
            : '选择实验室或设备，再点选同一天的起止节次。'
        }}
      </p>
    </div>
    <div class="row planner-actions">
      <button v-if="moving" @click="go('bookings')">放弃改期</button>
      <button v-else @click="go('catalog')" :aria-label="admin ? '维护资源' : '查找资源与资料'">
        <Search />{{ admin ? '维护资源' : '查找资源' }}
      </button>
      <button v-if="!admin && user?.can_book" class="primary" @click="assist">
        <WandSparkles />时段推荐
      </button>
    </div>
  </div>
  <section class="panel planner" aria-label="时段选择">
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
      <div class="row compact calendar-nav">
        <button class="icon" aria-label="上一周" title="上一周" @click="start = addDay(start, -7)">
          <ChevronLeft />
        </button>
        <button @click="goToday">今天</button>
        <button class="icon" aria-label="下一周" title="下一周" @click="start = addDay(start, 7)">
          <ChevronRight />
        </button>
        <button class="icon" aria-label="刷新周表" title="刷新周表" @click="load">
          <RotateCw :class="{ rotating: loading }" />
        </button>
      </div>
      <div class="row view-mode" role="group" aria-label="切换视图" v-if="!narrow">
        <button
          :aria-pressed="!daily"
          aria-label="周视图"
          title="周视图"
          @click="singleDay = false"
        >
          <Columns3 /><span>周</span>
        </button>
        <button :aria-pressed="daily" aria-label="日视图" title="日视图" @click="singleDay = true">
          <Rows3 /><span>日</span>
        </button>
      </div>
    </div>
    <div v-if="problem" role="alert" class="warning row spread wrap">
      {{ problem }}
      <button v-if="blocked && !admin && user?.can_book" @click="assist">找替代时段</button>
    </div>
    <div v-if="proposed && picked" role="status" class="info row spread wrap">
      <span>已在最新周表中选中建议时段，尚未提交。请核对后点击下方确认按钮。</span>
      <button @click="assist">换个时段</button>
    </div>
    <div v-if="!admin && !user?.can_book" class="warning">当前账号仅可浏览，预约权限未开启。</div>
    <div v-if="daily" class="day-strip" aria-label="日期选择">
      <button
        v-for="day in days"
        :key="day"
        :aria-label="day + ' ' + weekday(day)"
        :aria-pressed="day === focusDay"
        :class="{ today: day === today() }"
        @click="setFocus(day)"
      >
        {{ day === today() ? '今天' : weekday(day)
        }}<strong>{{ day.slice(5).replace('-', '/') }}</strong>
      </button>
    </div>
    <div v-if="daily" class="row spread day-name">
      <span>{{ focusDay }} · {{ weekday(focusDay) }}</span>
      <span v-if="cells[focusDay + '1']">可约 {{ freeCount(focusDay) }} 节</span>
    </div>
    <div class="time-grid" :aria-busy="loading" @pointerleave="hovering = undefined">
      <table class="week" :class="{ 'day-mode': daily }" aria-label="北辰校区教学节次">
        <thead v-if="!daily">
          <tr>
            <th scope="col">节次 <span>北辰校区</span></th>
            <th v-for="day in days" :key="day" scope="col" :class="{ now: day === today() }">
              <strong>{{ day === today() ? '今天' : weekday(day) }}</strong>
              <small>{{ day.slice(5).replace('-', '/') }}</small>
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(time, i) in times" :key="time">
            <th v-if="!daily" scope="row">
              <span class="period-num">{{ i + 1 }}</span><small
                >{{ time }}–{{ finish(i + 1) }}</small
              >
            </th>
            <td v-for="day in shownDays" :key="day">
              <button
                v-if="cells[day + (i + 1)]"
                :class="[
                  cells[day + (i + 1)].state,
                  {
                    own: own(day, i + 1),
                    preview: preview?.day === day && preview.a <= i + 1 && preview.b >= i + 1,
                    picked: selected(day, i + 1),
                  },
                ]"
                :title="cells[day + (i + 1)].reason"
                :aria-label="
                  day +
                  ' 第' +
                  (i + 1) +
                  '节 ' +
                  states[cells[day + (i + 1)].state] +
                  ' ' +
                  time +
                  '–' +
                  finish(i + 1)
                "
                :aria-pressed="selected(day, i + 1)"
                @pointerenter="showRange($event, day, i + 1)"
                @pointerleave="hovering = undefined"
                @click="choose(day, i + 1)"
              >
                <span v-if="daily" class="period-times"
                  >第 {{ i + 1 }} 节<small>{{ time }}–{{ finish(i + 1) }}</small></span
                >
                <span class="period-label">
                  <Check v-if="selected(day, i + 1)" />
                  {{
                    selected(day, i + 1)
                      ? '已选'
                      : own(day, i + 1)
                        ? '原时段'
                        : states[cells[day + (i + 1)].state]
                  }}
                </span>
              </button>
              <span v-else class="slot-loading" :class="{ skeleton: loading }">{{
                loading ? '' : '—'
              }}</span>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <div class="row spread wrap pickbar" :class="{ selection: !!picked }">
      <div class="row pick-info" aria-live="polite">
        <span class="calendar-tile"><CalendarRange /></span>
        <div>
          <strong v-if="picked"
            >{{ picked.day }} · {{ slotText(picked) }} <span>{{ clockRange(picked) }}</span></strong
          >
          <strong v-else>未选择时段</strong>
          <small>{{ labName(resource.lab) }} · {{ deviceName(resource.device) }}</small>
        </div>
      </div>
      <div class="row pick-actions">
        <button v-if="picked" class="link" @click="clearChoice">清除</button>
        <select v-if="admin" v-model="opening" aria-label="设置状态">
          <option :value="true">{{ resource.device ? '恢复设备' : '开放预约' }}</option>
          <option :value="false">{{ resource.device ? '停用设备' : '关闭预约' }}</option>
        </select>
        <button
          class="primary"
          :disabled="!picked || !!blocked || (!admin && !user?.can_book) || busy"
          @click="confirming = true"
        >
          {{ admin ? '调整开放状态' : moving ? '确认改期' : '确认预约' }}
        </button>
      </div>
    </div>
  </section>
  <p class="footnote planner-note">
    <Info /><span>
      {{
        admin
          ? '若调整影响已生效预约或课程，系统将拦截并提示。'
          : '点击首节与末节可选连续多节，提交时将再次核对空档。'
      }}
      <span>北辰校区 · 北京时间</span>
    </span>
  </p>
  <Modal
    v-if="confirming && picked"
    :title="admin ? '确认状态调整' : moving ? '确认新时段' : '确认预约信息'"
    @close="!busy && (confirming = false)"
  >
    <div class="info stack">
      <strong>{{ labName(resource.lab) }}</strong><span>{{ deviceName(resource.device) }}</span
      ><span>{{ picked.day }}&emsp;{{ weekday(picked.day) }}&emsp;{{ slotText(picked) }}</span
      ><span>北辰校区 · {{ clockRange(picked) }}</span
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
