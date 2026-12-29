<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import {
  CalendarDays,
  Clock3,
  Search,
  ChevronRight,
  CalendarSearch,
  SlidersHorizontal,
  Sunrise,
  Sun,
  Moon,
  ListChecks,
  LoaderCircle,
} from '@lucide/vue'
import {
  api,
  ApiError,
  moving,
  user,
  resource,
  startingPoint,
  assistantDraft,
  suggestion,
  addDay,
  go,
  today,
  times,
  finish,
  weekday,
  slotText,
  refreshCatalog,
} from './core'
import {
  need,
  target,
  gapNote,
  blockedText,
  invalid,
  type Matches,
  type Candidate,
} from './allocation'
import NeedFields from './NeedFields.vue'

const resultsPanel = ref<HTMLElement>()
const strategyPanel = ref<HTMLElement>()
const anchor = startingPoint.value || moving.value
const minDay = today(),
  maxDay = addDay(minDay, 27)
const date = ref(
  anchor && anchor.day >= minDay && anchor.day <= maxDay ? anchor.day : addDay(minDay, 1),
)
const days = ref(
  anchor
    ? Math.min(7, 1 + Math.round((Date.parse(maxDay) - Date.parse(date.value)) / 86400000))
    : 1,
)
const filters = ref(
  need(resource.lab, resource.device, 1, 10, anchor ? anchor.end_slot - anchor.start_slot + 1 : 2),
)
const priority = ref(anchor ? 'EARLIEST' : 'PRESERVE')
const pending = ref(''),
  error = ref('')
const fromAssistant = ref(false)
const matches = ref<Matches>(),
  account = user.value?.id
const choices = computed(() => matches.value?.choices || [])
const lastDay = computed(() => (date.value ? addDay(date.value, days.value - 1) : ''))
const inRange = computed(() => date.value >= minDay && lastDay.value <= maxDay)
const disabled = computed(() => !user.value?.can_book || !!pending.value)
const availableDays = computed(() =>
  date.value
    ? Math.min(
        7,
        Math.max(1, 1 + Math.round((Date.parse(maxDay) - Date.parse(date.value)) / 86400000)),
      )
    : 1,
)
let alive = true
let queryRevision = 0
onMounted(() => {
  refreshCatalog().catch(fail)
})
onUnmounted(() => {
  alive = false
})
watch(
  [date, days, filters, priority],
  () => {
    queryRevision++
    matches.value = undefined
    error.value = ''
  },
  { deep: true, flush: 'sync' },
)
watch(date, () => {
  days.value = Math.min(days.value, availableDays.value)
})
function fail(e: unknown) {
  error.value = e instanceof ApiError ? e.message : '请求暂不可用，请重试或手动选择条件。'
}
watch(
  assistantDraft,
  (d) => {
    if (!d) return
    if (
      moving.value &&
      ((d.lab_id && d.lab_id !== moving.value.lab_id) ||
        (d.device_id && d.device_id !== (moving.value.device_id || 0)))
    ) {
      error.value = '改期不能更换资源，请先结束改期再选择其他资源。'
      assistantDraft.value = undefined
      return
    }
    filters.value = need(
      moving.value?.lab_id ?? d.lab_id,
      moving.value ? moving.value.device_id || 0 : d.device_id,
      d.first,
      d.last,
      d.length,
      d.course_id,
    )
    date.value = d.day
    days.value = d.days
    priority.value = d.priority
    fromAssistant.value = true
    assistantDraft.value = undefined
  },
  { immediate: true },
)
async function search() {
  if (disabled.value || !inRange.value || invalid(filters.value)) return
  const revision = ++queryRevision
  pending.value = 'query'
  error.value = ''
  matches.value = undefined
  try {
    const r = await api<Matches>('/allocation/suggest', {
      day: date.value,
      days: days.value,
      need: filters.value,
      priority: priority.value,
      moving_id: moving.value?.id || 0,
      version: moving.value?.version || 0,
    })
    if (!alive || account !== user.value?.id || queryRevision !== revision) return
    matches.value = r
    await nextTick()
    if (window.innerWidth <= 1100) resultsPanel.value?.scrollIntoView({ block: 'start' })
  } catch (e) {
    if (alive && queryRevision === revision) fail(e)
  } finally {
    pending.value = ''
  }
}
function adopt(c: Candidate) {
  if (!user.value?.can_book || account !== user.value.id) return
  resource.lab = c.lab_id
  resource.device = c.device_id
  suggestion.value = { ...c }
  go('week')
}
const dayParts = [
  { name: '上午', first: 1, last: 4, icon: Sunrise },
  { name: '下午', first: 5, last: 8, icon: Sun },
  { name: '晚间', first: 9, last: 10, icon: Moon },
]
function setWindow(first: number, last: number) {
  const n = filters.value
  const same = n.first === first && n.last === last
  n.first = same ? 1 : first
  n.last = same ? 10 : last
  if (window.innerWidth <= 1100) {
    nextTick(() => strategyPanel.value?.scrollIntoView({ block: 'center' }))
  }
}
function widen() {
  days.value = availableDays.value
  filters.value.first = 1
  filters.value.last = 10
  search()
}
</script>
<template>
  <div class="row spread wrap title">
    <div>
      <h1>时段推荐</h1>
      <p>
        {{
          moving
            ? '正在为预约 #' + moving.id + ' 查找新时段，原预约会保留到改期成功。'
            : '按资源和时间范围查找空档，选定后回到周表确认。'
        }}
      </p>
    </div>
    <button @click="go('week')"><CalendarDays />返回周表</button>
  </div>
  <p v-if="!user?.can_book" class="warning">当前账号暂无预约权限，请联系管理员。</p>
  <p v-if="fromAssistant" class="info" style="margin-bottom: 16px">
    已带入预约助手整理的条件。请核对日期、资源和节数，再查找可约时段。
  </p>
  <div v-if="error" class="warning top" role="alert">{{ error }}</div>
  <div class="workspace">
    <section class="panel area">
      <h2 class="row section-head"><SlidersHorizontal />查找条件</h2>
      <p v-if="anchor">沿用原资源和所需节数，时间范围可调整。</p>
      <form @submit.prevent="search">
        <fieldset :disabled="!!pending">
          <div class="dates">
            <label
              >起始日期<input type="date" v-model="date" :min="minDay" :max="maxDay" required
            /></label>
            <label
              >搜索天数<select v-model.number="days">
                <option v-for="i in availableDays" :key="i" :value="i">
                  {{ i === 1 ? '仅当天' : i + ' 天内' }}
                </option>
              </select></label
            >
          </div>
          <NeedFields v-model="filters" :locked="!!moving" />
          <div class="strategy" ref="strategyPanel">
            <span>推荐顺序</span>
            <div>
              <button
                type="button"
                :aria-pressed="priority === 'PRESERVE'"
                :class="{ active: priority === 'PRESERVE' }"
                @click="priority = 'PRESERVE'"
              >
                保留更多连约空档
              </button>
              <button
                type="button"
                :aria-pressed="priority === 'EARLIEST'"
                :class="{ active: priority === 'EARLIEST' }"
                @click="priority = 'EARLIEST'"
              >
                最早可约
              </button>
            </div>
          </div>
          <small>{{
            priority === 'PRESERVE'
              ? '优先减少被占用的连约窗口，同等情况下优先更早时段。'
              : '按日期和开始节次排序，同等情况下优先保留连约窗口。'
          }}</small>
          <button
            type="submit"
            class="primary big action"
            :disabled="disabled || !inRange || invalid(filters)"
          >
            <Search />{{ pending === 'query' ? '正在查找…' : '查找可约时段' }}
          </button>
        </fieldset>
      </form>
    </section>
    <section ref="resultsPanel" class="panel area picks" aria-live="polite">
      <div class="row spread wrap">
        <h2 class="row section-head"><ListChecks />可选方案</h2>
        <small v-if="matches">{{ matches.as_of.slice(11, 19) }} 查询 · 北京时间</small>
      </div>
      <div v-if="!matches" class="before-search">
        <div class="waiting">
          <div class="calendar-spot">
            <LoaderCircle v-if="pending === 'query'" class="rotating" />
            <CalendarSearch v-else />
          </div>
          <strong>{{ pending === 'query' ? '正在读取最新周表' : '查找适合你的空档' }}</strong>
          <p>系统会排除已约、课程占用和未开放的节次。<br />查找结果不会占用资源。</p>
        </div>
        <div class="shortcuts">
          <div class="row spread wrap">
            <strong>快速选择时段</strong>
            <small>北辰校区 · 北京时间</small>
          </div>
          <div class="quick-periods">
            <button
              v-for="p in dayParts"
              :key="p.first"
              :disabled="!!pending || filters.length > p.last - p.first + 1"
              :aria-pressed="filters.first === p.first && filters.last === p.last"
              :class="{ active: filters.first === p.first && filters.last === p.last }"
              @click="setWindow(p.first, p.last)"
            >
              <component :is="p.icon" /><strong>{{ p.name }}</strong>
              <span>{{ times[p.first - 1] }}–{{ finish(p.last) }}</span>
            </button>
          </div>
          <small>{{
            filters.length > 4
              ? '时长超过半天，请手动设置起止节次。'
              : filters.length > 2
                ? '晚间只有两节，请缩短时长或手动选择。'
                : '点击时段填入起止节次，再次点击恢复全天。'
          }}</small>
        </div>
      </div>
      <template v-else>
        <p v-if="!choices.length">
          未找到能完整容纳 {{ filters.length }} 节的空档。可以扩大搜索范围，或调整课程条件。
        </p>
        <button
          v-if="
            !choices.length && (days < availableDays || filters.first !== 1 || filters.last !== 10)
          "
          class="top"
          @click="widen"
        >
          放宽至全天 · {{ availableDays }} 天内
        </button>
        <p v-else-if="choices.length">
          共 {{ matches.feasible }} 个可行方案，展示前
          {{ choices.length }} 个。选中后请在周表中确认。
        </p>
        <div
          v-for="(c, i) in choices"
          :key="[c.lab_id, c.day, c.start_slot].join('/')"
          class="pick"
          :class="{ best: i === 0 }"
        >
          <div class="row spread wrap">
            <strong
              ><span v-if="i === 0" class="first-tag">首选</span>{{ c.day.slice(5) }}
              {{ weekday(c.day) }} · {{ slotText(c) }}</strong
            >
            <span class="row compact time"
              ><Clock3 />{{ times[c.start_slot - 1] }}–{{ finish(c.end_slot) }}</span
            >
          </div>
          <p>{{ target(c) }}</p>
          <p v-if="i === 0" class="why">
            {{
              priority === 'PRESERVE'
                ? '首选方案在本次条件下保留的连约窗口最多'
                : '首选方案从最早的可行节次开始'
            }}，还剩 {{ matches.pairs_before - c.lost_pairs }} / {{ matches.pairs_before }} 个窗口。
          </p>
          <div class="row spread wrap">
            <small>减少 {{ c.lost_pairs }} 个连约窗口</small>
            <button :disabled="disabled" @click="adopt(c)">去周表核对<ChevronRight /></button>
          </div>
        </div>
        <details class="detail">
          <summary>查看计算依据与排除原因</summary>
          <p>{{ gapNote }}</p>
          <p>
            本次范围内原有 {{ matches.pairs_before }} 个连约窗口。{{
              moving ? '计算时仅排除了本单的原时段。' : ''
            }}
          </p>
          <p v-if="blockedText(matches.blocked)">
            被排除的候选按首个原因统计。{{ blockedText(matches.blocked) }}
          </p>
          <p v-else>没有因资源状态被排除的候选。</p>
        </details>
      </template>
    </section>
  </div>
</template>
<style scoped>
.area {
  padding: clamp(16px, 2vw, 25px);
}
.time {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--accent);
  font-size: 13px;
}
.time svg,
.pick button svg {
  width: 15px;
  height: 15px;
}
.workspace {
  display: grid;
  grid-template-columns: minmax(364px, 0.95fr) minmax(0, 1.05fr);
  gap: 18px;
  margin-top: 0;
  align-items: stretch;
}
fieldset {
  border: 0;
  margin: 18px 0 0;
  padding: 0;
  min-width: 0;
  display: grid;
  gap: 15px;
}
.dates {
  display: grid;
  gap: 13px;
  grid-template-columns: 1.2fr 1fr;
}
.strategy {
  border-top: 1px solid var(--line);
  padding-top: 15px;
  font-size: 13px;
  color: #425277;
}
.strategy div {
  margin-top: 7px;
  display: flex;
  gap: 8px;
}
.strategy button {
  flex: 1;
  white-space: normal;
  font-size: 13px;
}
.action {
  width: 100%;
}
.picks {
  scroll-margin-top: 80px;
  display: flex;
  flex-direction: column;
  min-height: 360px;
}
.section-head {
  gap: 9px;
}
.section-head svg.lucide {
  color: var(--accent);
  height: 19px;
  width: 19px;
}
.before-search {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.waiting {
  text-align: center;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  flex: 1;
  padding: 35px 0 28px;
  min-height: 235px;
}
.calendar-spot {
  display: grid;
  place-items: center;
  color: #5560dc;
  background: linear-gradient(145deg, #edf1ff, #e6eaff);
  border-radius: 23px;
  height: 74px;
  width: 74px;
  box-shadow: 0 0 0 10px #f7f8ff;
  position: relative;
  margin-bottom: 25px;
}
.calendar-spot:before,
.calendar-spot:after {
  content: '';
  display: block;
  width: 7px;
  height: 7px;
  background: #47c1ac;
  border-radius: 50%;
  position: absolute;
  left: -18px;
  top: 65%;
}
.calendar-spot:after {
  left: auto;
  right: -18px;
  top: 9%;
  background: #f6ba4e;
}
.calendar-spot svg.lucide {
  width: 37px;
  height: 37px;
  stroke-width: 1.7;
}
.waiting strong {
  font-size: 17px;
}
.waiting p {
  font-size: 13px;
  line-height: 1.85;
}
.shortcuts {
  border-top: 1px solid var(--line);
  padding-top: 19px;
}
.shortcuts .row strong {
  font-size: 15px;
}
.shortcuts small {
  font-size: 12px;
}
.quick-periods {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin: 15px 0 12px;
}
.quick-periods button {
  display: flex;
  flex-direction: column;
  border-radius: 12px;
  gap: 4px;
  padding: 14px 3px 12px;
  white-space: nowrap;
}
.quick-periods .lucide {
  width: 21px;
  height: 21px;
  color: #357fbb;
  margin-bottom: 2px;
}
.quick-periods button:nth-child(2) .lucide {
  color: #d28618;
}
.quick-periods button:nth-child(3) .lucide {
  color: #7460dc;
}
.quick-periods span {
  font-size: 12px;
  color: var(--dim);
}
.pick {
  margin-top: 13px;
  padding: 14px 15px;
  border: 1px solid var(--line);
  border-radius: 11px;
}
.pick p {
  margin: 3px 0;
}
.pick .why {
  font-size: 13px;
  color: #35469e;
  margin: 6px 0 9px;
}
.pick.best {
  background: #f6f8ff;
  border-color: #a5b6fa;
}
.pick button {
  font-size: 13px;
  min-height: 32px;
  padding: 5px 9px;
  color: var(--accent);
}
.pick .row {
  gap: 5px;
}
.first-tag {
  display: inline-block;
  border-radius: 4px;
  background: var(--accent);
  color: white;
  font-weight: 500;
  padding: 2px 6px;
  font-size: 11px;
  margin-right: 7px;
}
.detail {
  margin-top: 16px;
  font-size: 13px;
  color: var(--dim);
}
summary {
  cursor: pointer;
  color: var(--accent);
}
@media (max-width: 1100px) {
  .workspace {
    grid-template-columns: 1fr;
  }
  .picks {
    min-height: auto;
  }
  .waiting {
    min-height: 150px;
    padding-block: 25px 8px;
  }
  .quick-periods button {
    padding-block: 9px;
  }
  .shortcuts {
    padding-top: 13px;
  }
}
@media (max-width: 620px) {
  .dates {
    grid-template-columns: 1.4fr 1fr;
  }
  .workspace {
    gap: 12px;
  }
}
@media (max-width: 500px) {
  .area {
    padding: 16px 14px;
  }
  .before-search {
    gap: 13px;
  }
  .waiting p {
    font-size: 12px;
  }
  .quick-periods {
    gap: 6px;
  }
  .quick-periods span {
    font-size: 11px;
    letter-spacing: -0.03em;
  }
  .dates {
    grid-template-columns: minmax(0, 1.3fr) minmax(0, 1fr);
    gap: 10px;
  }
  .dates input,
  .dates select {
    width: 100%;
    padding-inline: 6px;
  }
  .strategy button {
    font-size: 12px;
    padding-inline: 5px;
  }
  .pick {
    padding: 11px;
  }
}
@media (max-width: 350px) {
  .quick-periods span {
    font-size: 10px;
  }
  .quick-periods button {
    padding-inline: 0;
  }
  .shortcuts .row {
    gap: 5px;
  }
}
@media (min-width: 1101px) and (max-height: 815px) {
  .area {
    padding: 19px 21px;
  }
  fieldset {
    gap: 12px;
    margin-top: 14px;
  }
}
</style>
