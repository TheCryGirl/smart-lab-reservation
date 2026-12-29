<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { ChartNoAxesCombined, Download, Plus, Trash2, ArrowRight, Play, Info } from '@lucide/vue'
import {
  api,
  ApiError,
  catalog,
  addDay,
  today,
  refreshCatalog,
  slotText,
  times,
  clockRange,
} from './core'
import {
  need,
  blockedText,
  invalid,
  describe,
  gapNote,
  target,
  type Decision,
  type Need,
} from './allocation'
import NeedFields from './NeedFields.vue'

const minDay = today(),
  maxDay = addDay(minDay, 27)
const date = ref(addDay(minDay, 2)),
  rows = ref<Need[]>([]),
  selected = ref(0),
  busy = ref(false)
const outputPanel = ref<HTMLElement>()
const rowList = ref<HTMLElement>()
function shortTarget(pick: { lab_id: number; device_id: number }) {
  const lab = catalog.value.labs.find((l) => l.id === pick.lab_id)
  const dev = catalog.value.devices.find((d) => d.id === pick.device_id)
  return (lab?.code ?? '') + ' / ' + (dev?.code ?? '整室')
}
const result = ref<Decision>(),
  error = ref(''),
  tab = ref<'sequential' | 'optimized'>('optimized')
const room = computed(() => catalog.value.labs.find((l) => l.code === 'A301')?.id)
const one = computed(
  () => catalog.value.devices.find((d) => d.code === 'D01' && d.lab_id === room.value)?.id,
)
const two = computed(
  () => catalog.value.devices.find((d) => d.code === 'D02' && d.lab_id === room.value)?.id,
)
const course = computed(() => catalog.value.courses.find((c) => c.code === 'K01')?.id)
function sample(multi = false) {
  if (multi && course.value && room.value) {
    rows.value = [need(0, 0, 5, 6, 2, course.value), need(room.value, 0, 5, 6, 2)]
  } else if (room.value && one.value && two.value) {
    rows.value = [
      need(room.value, one.value, 1, 4, 2),
      need(room.value, 0, 1, 2, 2),
      need(room.value, two.value, 3, 4, 2),
    ]
  } else {
    rows.value = [need(0, 0, 1, 4, 2), need(0, 0, 1, 2, 2)]
  }
  selected.value = 0
}
sample()
onMounted(() => {
  refreshCatalog().catch(() => {
    error.value = '资源目录暂未更新，请刷新页面核对。'
  })
})
watch(
  [rows, date],
  () => {
    result.value = undefined
    error.value = ''
  },
  { deep: true, flush: 'sync' },
)
const base = computed(() => result.value?.plans.sequential),
  best = computed(() => result.value?.plans.optimized)
const view = computed(() => result.value?.plans[tab.value])
const metrics = computed(() => {
  const a = base.value,
    b = best.value
  if (!a || !b || !result.value) return []
  const all = result.value.pairs_before
  return [
    { name: '已满足需求', old: a.accepted, now: b.accepted, unit: '笔' },
    { name: '已满足节数', old: a.periods, now: b.periods, unit: '节' },
    { name: '剩余连约窗口', old: all - a.lost_pairs, now: all - b.lost_pairs, unit: '个' },
    { name: '总起始偏移', old: a.delay, now: b.delay, unit: '节' },
  ]
})
function add() {
  if (rows.value.length >= 8) return
  rows.value.push(need(room.value || 0))
  selected.value = rows.value.length - 1
  nextTick(() => {
    if (rowList.value) rowList.value.scrollTop = rowList.value.scrollHeight
  })
}
function remove() {
  if (rows.value.length <= 2) return
  rows.value.splice(selected.value, 1)
  selected.value = Math.min(selected.value, rows.value.length - 1)
}
async function compare() {
  if (busy.value || rows.value.some(invalid)) return
  error.value = ''
  busy.value = true
  result.value = undefined
  try {
    result.value = await api<Decision>('/admin/allocation/compare', {
      day: date.value,
      requests: rows.value,
    })
    tab.value = 'optimized'
    await nextTick()
    outputPanel.value?.scrollIntoView({ block: 'start' })
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : '读取周表失败，请重新推演。'
  } finally {
    busy.value = false
  }
}
function save() {
  if (!result.value) return
  const body = {
    kind: 'READ_ONLY_SIMULATION',
    day: date.value,
    requests: rows.value,
    resources: rows.value.map((r) => target(r)),
    result: result.value,
  }
  const url = URL.createObjectURL(
    new Blob([JSON.stringify(body, null, 2)], { type: 'application/json' }),
  )
  const a = document.createElement('a')
  a.href = url
  a.download = '调配推演-' + date.value + '.json'
  a.click()
  window.setTimeout(() => URL.revokeObjectURL(url), 2000)
}
</script>
<template>
  <div class="row spread wrap title">
    <div>
      <h1>调配推演</h1>
      <p>用同一天的资源数据对比顺序分配和联合调配。推演不会写入预约。</p>
    </div>
    <button v-if="result" @click="save"><Download />导出本次推演</button>
  </div>
  <div class="panel input-panel">
    <div class="row spread wrap">
      <label class="date-field"
        >推演日期<input v-model="date" type="date" :min="minDay" :max="maxDay" :disabled="busy"
      /></label>
      <div class="row wrap compact samples">
        <span class="dim">载入示例</span>
        <button :disabled="busy || !one || !two" @click="sample(false)">整室与设备</button>
        <button :disabled="busy || !course || !room" @click="sample(true)">跨室调配</button>
      </div>
    </div>
    <p class="example">
      示例会替换下方草稿。每笔代表一份独立需求，可分别修改时间窗口、资源与连续节数。
    </p>
    <div class="editor">
      <div>
        <div class="list" ref="rowList">
          <button
            v-for="(row, i) in rows"
            :key="i"
            class="entry"
            :class="{ active: selected === i }"
            :aria-pressed="selected === i"
            @click="selected = i"
          >
            <b>{{ String(i + 1).padStart(2, '0') }}</b>
            <span
              ><strong>{{ target(row) }}</strong
              ><small
                >第 {{ row.first }}–{{ row.last }} 节内 · 连续 {{ row.length }} 节</small
              ></span
            >
            <small v-if="invalid(row)" class="error">需调整</small>
          </button>
        </div>
        <button class="more" :disabled="busy || rows.length >= 8" @click="add">
          <Plus />添加需求 {{ rows.length }} / 8
        </button>
      </div>
      <div class="form">
        <div class="row spread wrap">
          <h2>需求 {{ selected + 1 }}</h2>
          <button class="link" :disabled="rows.length <= 2 || busy" @click="remove">
            <Trash2 />移除
          </button>
        </div>
        <fieldset :disabled="busy"><NeedFields v-model="rows[selected]" /></fieldset>
        <div class="row end wrap">
          <small>单日 2 至 8 笔，不改动现有安排。</small>
          <button
            class="primary"
            :disabled="busy || !date || date < minDay || date > maxDay || rows.some(invalid)"
            @click="compare"
          >
            <Play />{{ busy ? '正在计算…' : '比较两种方案' }}
          </button>
        </div>
      </div>
    </div>
    <div v-if="error" class="warning" role="alert">{{ error }}</div>
  </div>
  <section
    ref="outputPanel"
    v-if="result && base && best && view"
    class="panel board"
    aria-live="polite"
  >
    <div class="row spread wrap">
      <div>
        <h2>
          联合调配{{
            best.accepted > base.accepted
              ? '多满足 ' + (best.accepted - base.accepted) + ' 笔需求'
              : '与顺序方案满足相同笔数'
          }}
        </h2>
        <p>
          {{ date }} · {{ result.as_of.slice(11, 19) }} 快照 · 搜索
          {{ result.plans.nodes.toLocaleString() }} 个节点
        </p>
      </div>
      <strong class="status" :class="{ limited: !result.plans.exact }">{{
        result.plans.exact ? '本批约束下已证最优' : '达到搜索上限 · 当前可行方案'
      }}</strong>
    </div>
    <div class="metrics">
      <div v-for="m in metrics" :key="m.name">
        <small>{{ m.name }}</small>
        <div class="row">
          <span>{{ m.old }}</span><ArrowRight /><b>{{ m.now }}</b
          ><small>{{ m.unit }}</small>
        </div>
      </div>
    </div>
    <div class="row spread wrap">
      <div class="row compact">
        <button
          :aria-pressed="tab === 'sequential'"
          :class="{ active: tab === 'sequential' }"
          @click="tab = 'sequential'"
        >
          顺序分配
        </button>
        <button
          :aria-pressed="tab === 'optimized'"
          :class="{ active: tab === 'optimized' }"
          @click="tab = 'optimized'"
        >
          联合调配
        </button>
      </div>
      <small class="row compact"><i></i>拟安排节次</small>
    </div>
    <div class="timeline">
      <div class="strip">
        <strong>节次 · 北辰校区</strong
        ><span v-for="s in 10" :key="s"
          >{{ s }}<small>{{ times[s - 1] }}</small></span
        >
      </div>
      <div v-for="(pick, i) in view.assigned" :key="i" class="strip">
        <strong :title="describe(pick)"
          >{{ i + 1 }} · {{ pick ? shortTarget(pick) : '未排入' }}</strong
        >
        <span
          v-for="s in 10"
          :key="s"
          :class="{ filled: pick && s >= pick.start_slot && s <= pick.end_slot }"
          :title="
            '需求 ' + (i + 1) + ' · 第' + s + '节 · ' + clockRange({ start_slot: s, end_slot: s })
          "
          >{{ pick && s >= pick.start_slot && s <= pick.end_slot ? '✓' : '·' }}</span
        >
      </div>
    </div>
    <div class="scroll">
      <table>
        <thead>
          <tr>
            <th>需求</th>
            <th>可选数</th>
            <th>顺序分配</th>
            <th>联合调配</th>
            <th>变化说明</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(pick, i) in best.assigned" :key="i">
            <th scope="row"><span class="phone-only">需求 </span>{{ i + 1 }}</th>
            <td><span class="phone-only">可选数&emsp;</span>{{ result.feasible[i] }}</td>
            <td>
              <span class="phone-only">顺序分配</span>{{ describe(base.assigned[i])
              }}<small v-if="base.assigned[i]">{{ clockRange(base.assigned[i]) }}</small>
            </td>
            <td>
              <span class="phone-only">联合调配</span>{{ describe(pick)
              }}<small v-if="pick">{{ clockRange(pick) }}</small>
            </td>
            <td>
              <span v-if="!pick">{{
                !result.feasible[i]
                  ? blockedText(result.blocked[i]) || '无可选时段'
                  : '与其他需求竞争，当前方案未排入'
              }}</span>
              <span v-else-if="!base.assigned[i]" class="gain">新增满足</span>
              <span v-else-if="pick.lab_id !== base.assigned[i]?.lab_id">调至其他可用实验室</span>
              <span v-else-if="pick.start_slot !== base.assigned[i]?.start_slot"
                >调整至 {{ slotText(pick) }}</span
              >
              <span v-else>不变</span>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
  <section v-else class="panel explain">
    <ChartNoAxesCombined />
    <div>
      <h2>固定时段与灵活需求如何协调</h2>
      <p>
        在没有占用的日期载入“整室与设备”。第 1 笔可以后移到第 3–4 节，与另一台设备并行使用，给第 2
        笔留出整室。实际结果取决于所选日期的占用。
      </p>
    </div>
  </section>
  <div class="rules">
    <h3 class="row compact"><Info />如何判断方案更好</h3>
    <p>
      顺序分配按输入顺序取最早可行时段，同一时刻按房间编号 ID
      决定。联合调配先满足更多笔，再满足更多请求节数，然后保留更多连约窗口，最后尽量提早开始。总起始偏移为各笔开始节次与可接受最早节次之差的总和。
    </p>
    <p>
      {{ gapNote }} 已满足节数按需求相加，同一时段不同设备可并行。搜索达到 200,000
      个节点即保留当前方案，未证明最优时会明确标注。
    </p>
  </div>
</template>
<style scoped>
.input-panel,
.board,
.explain {
  padding: clamp(16px, 2vw, 24px);
}
.date-field {
  flex-direction: row;
  align-items: center;
  gap: 10px;
}
.example {
  font-size: 13px;
  margin-top: 11px;
}
.editor {
  display: grid;
  grid-template-columns: minmax(210px, 0.73fr) minmax(0, 2fr);
  border-top: 1px solid var(--line);
  margin-top: 15px;
  padding-top: 17px;
  gap: 24px;
}
.list {
  display: flex;
  flex-direction: column;
  gap: 7px;
  max-height: 281px;
  overflow-y: auto;
}
.entry {
  display: flex;
  justify-content: flex-start;
  gap: 11px;
  text-align: left;
  white-space: normal;
  min-height: 61px;
  flex: none;
}
.entry b {
  font-size: 15px;
  color: var(--accent);
}
.entry strong {
  font-size: 13px;
  font-weight: 600;
}
.entry small {
  font-size: 12px;
}
.error {
  color: var(--red);
}
.board {
  scroll-margin-top: 80px;
}
.more {
  margin-top: 7px;
  width: 100%;
  border-style: dashed;
  color: var(--accent);
  flex: none;
}
.form {
  min-width: 0;
}
fieldset {
  padding: 0;
  border: none;
  margin: 12px 0 20px;
  min-width: 0;
}
.board,
.explain {
  margin-top: 18px;
}
.explain {
  display: flex;
  gap: 16px;
  align-items: center;
}
.explain > svg {
  color: var(--accent);
  width: 36px;
  height: 36px;
}
.status {
  font-size: 13px;
  background: #ecf0ff;
  padding: 6px 11px;
  border-radius: 6px;
  color: var(--accent);
}
.status.limited {
  background: #fff3db;
  color: #805315;
}
.metrics {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 10px;
  margin: 18px 0;
}
.metrics > div {
  background: #f5f7fc;
  border-radius: 10px;
  padding: 12px 15px;
}
.metrics span {
  font-size: 20px;
  color: var(--dim);
}
.metrics b {
  color: var(--accent);
  font-size: 25px;
}
.metrics .row {
  gap: 8px;
}
.strip {
  display: grid;
  grid-template-columns: minmax(135px, 1.8fr) repeat(10, 1fr);
  gap: 4px;
  margin: 4px 0;
  align-items: center;
}
.strip strong {
  font-size: 13px;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.strip span {
  background: #f0f3fa;
  color: #637397;
  text-align: center;
  padding: 4px;
  border-radius: 4px;
  font-size: 13px;
}
.strip:first-child span {
  background: none;
}
.strip .filled,
i {
  background: #4456d3;
  color: #fff;
}
i {
  width: 12px;
  height: 12px;
  border-radius: 3px;
}
.timeline {
  margin: 12px 0 22px;
}
.scroll table {
  font-size: 13px;
  min-width: 660px;
}
.scroll td {
  white-space: normal;
}
.gain {
  color: var(--accent);
  font-weight: 600;
}
.rules {
  margin: 18px 0;
  font-size: 13px;
}
.rules h3 {
  font-size: 14px;
}
.rules svg {
  width: 15px;
}
@media (max-width: 1080px) {
  .metrics {
    grid-template-columns: repeat(2, 1fr);
  }
  .editor {
    gap: 15px;
    grid-template-columns: 210px minmax(0, 1fr);
  }
}
@media (max-width: 790px) {
  .editor {
    display: block;
  }
  .list {
    margin-bottom: 12px;
    max-height: 211px;
  }
  .strip {
    grid-template-columns: 94px repeat(10, 1fr);
    gap: 2px;
  }
  .strip span {
    padding: 4px 0;
    font-size: 11px;
  }
  .strip strong {
    font-size: 11px;
    white-space: normal;
  }
  .explain {
    align-items: flex-start;
  }
  .explain > svg {
    width: 21px;
    height: 21px;
  }
}
@media (max-width: 470px) {
  .metrics .row {
    gap: 4px;
  }
  .metrics > div {
    padding: 9px;
  }
  .metrics b,
  .metrics span {
    font-size: 17px;
  }
  .date-field {
    display: grid;
    grid-template-columns: 64px 1fr;
    width: 100%;
  }
  .metrics small {
    font-size: 12px;
  }
}
.board .metrics > div:first-child {
  background: #ebefff;
}
.board .metrics > div:first-child > small {
  color: #4757aa;
}
.board .metrics svg.lucide {
  width: 16px;
  color: #939db5;
}
.entry span {
  min-width: 0;
  overflow-wrap: anywhere;
}
.entry.active {
  background: #edf0ff;
}
.entry b {
  flex: none;
}
.status:not(.limited) {
  background: #e3f7f0;
  color: var(--green);
}
.strip:first-child > span {
  color: #40527b;
  font-weight: 600;
}
.strip:first-child small {
  font-size: 11px;
  margin-top: 2px;
}
.strip .filled {
  background: #545fe0;
}
.scroll th[scope='row'] {
  background: none;
  border-bottom: 1px solid var(--line);
}
.scroll td small {
  font-size: 12px;
  margin-top: 4px;
}
.explain {
  background: linear-gradient(109deg, #f0f3ff, #fff);
  border-color: #dde4fb;
}
.explain p {
  font-size: 13px;
  line-height: 1.8;
}
.phone-only {
  display: none;
}
@media (max-width: 960px) {
  .strip:first-child small {
    display: none;
  }
  .strip:first-child strong {
    font-size: 11px;
  }
  .entry {
    padding-inline: 9px;
  }
}
@media (max-width: 790px) {
  .form {
    margin-top: 16px;
    border-top: 1px solid var(--line);
    padding-top: 12px;
  }
  .samples button {
    font-size: 13px;
    padding-inline: 10px;
  }
  .scroll table {
    display: block;
    width: 100%;
    min-width: 0;
    white-space: normal;
  }
  .scroll thead {
    position: absolute;
    width: 1px;
    height: 1px;
    clip-path: inset(50%);
    overflow: hidden;
  }
  .scroll tbody {
    display: grid;
    gap: 12px;
  }
  .scroll tr {
    display: grid;
    gap: 9px;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    border: 1px solid var(--line);
    padding: 13px;
    border-radius: 11px;
  }
  .scroll tr th[scope='row'],
  .scroll tr td {
    background: none;
    padding: 0;
    border: 0;
    overflow-wrap: anywhere;
    font-size: 13px;
  }
  .phone-only {
    display: inline;
  }
  .scroll tr td:nth-child(2) {
    text-align: right;
    color: var(--dim);
  }
  .scroll tr td:nth-child(3),
  .scroll tr td:nth-child(4) {
    padding: 8px 9px;
    border-radius: 8px;
    background: #f6f8fb;
  }
  .scroll tr td:nth-child(4) {
    background: var(--soft);
  }
  .scroll tr td:nth-child(3) span,
  .scroll tr td:nth-child(4) span {
    display: block;
    color: var(--dim);
    font-size: 12px;
    margin-bottom: 2px;
  }
  .scroll tr td:nth-child(4) span {
    color: var(--accent);
  }
  .scroll tr td:last-child {
    grid-column: 1/-1;
    font-size: 12px;
    color: #53648a;
  }
}
@media (max-width: 470px) {
  .form .row.end.wrap {
    gap: 8px;
    justify-content: space-between;
  }
  .form .row.end.wrap small {
    font-size: 12px;
  }
  .form .row.end.wrap .primary {
    flex: 1;
    font-size: 13px;
    padding-inline: 9px;
  }
  .board .row.compact button,
  .samples button {
    font-size: 12px;
    padding: 5px 8px;
    min-height: 33px;
  }
  .board .metrics {
    gap: 7px;
  }
  .board .metrics span,
  .board .metrics b {
    font-size: 18px;
  }
  .board .metrics .row {
    flex-wrap: wrap;
  }
  .board .strip {
    grid-template-columns: minmax(65px, 1fr) repeat(10, minmax(0, 0.27fr));
  }
  .explain {
    gap: 10px;
  }
}
</style>
