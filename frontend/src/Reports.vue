<script setup lang="ts">
import { computed, ref, watch, onMounted, onUnmounted, nextTick } from 'vue'
import {
  Printer,
  ChartLine,
  TableProperties,
  ArrowUpRight,
  ChartPie,
  CalendarClock,
  CalendarCheck2,
  LockKeyhole,
  Search,
  RotateCcw,
  MousePointerClick,
  ClipboardList,
} from '@lucide/vue'
import * as echarts from 'echarts/core'
import { LineChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { SVGRenderer } from 'echarts/renderers'
import {
  api,
  query,
  report,
  today,
  addDay,
  catalog,
  labName,
  deviceName,
  statuses,
  slotText,
  clockRange,
  type Booking,
  go,
} from './core'
echarts.use([LineChart, GridComponent, TooltipComponent, SVGRenderer])
type Counter = {
  lab_id: number
  device_id: number
  label: string
  available: number
  direct: number
  locked: number
  rate: number | null
}
type Stats = { rooms: Counter[]; devices: Counter[]; trend: Counter[] }
type Page = { items: (Booking & { username: string; name: string })[]; total: number }
const from = ref(today()),
  to = ref(addDay(today(), 6)),
  room = ref(0),
  device = ref(0),
  status = ref<keyof typeof statuses | ''>('')
const mode = ref<'ROOM' | 'DEVICE' | 'ALL'>('ROOM')
const detail = ref(false),
  locked = ref(false),
  byDay = ref(false)
const page = ref(1),
  descending = ref(true),
  busy = ref(false),
  failed = ref(false)
const stats = ref<Stats>({ rooms: [], devices: [], trend: [] })
const data = ref<Page>({ items: [], total: 0 })
const plot = ref<HTMLElement>()
let chart: echarts.ECharts | undefined
const devices = computed(() =>
  catalog.value.devices.filter((d) => !room.value || d.lab_id === room.value),
)
const title = computed(() =>
  mode.value === 'ROOM' ? '整室' : mode.value === 'DEVICE' ? '设备' : '全部',
)
const ranked = computed(() => {
  const list = mode.value === 'DEVICE' ? stats.value.devices : stats.value.rooms
  return [...list].sort((a, b) =>
    a.rate === null ? 1 : b.rate === null ? -1 : (a.rate - b.rate) * (descending.value ? -1 : 1),
  )
})
const total = computed(() =>
  ranked.value.reduce(
    (t, r) => ({
      available: t.available + r.available,
      direct: t.direct + r.direct,
      locked: t.locked + r.locked,
    }),
    { available: 0, direct: 0, locked: 0 },
  ),
)
function percent(v: number | null) {
  return v == null ? '无可约时段' : v.toFixed(2) + '%'
}
function draw() {
  if (!plot.value) return
  chart?.dispose()
  chart = echarts.init(plot.value, undefined, { renderer: 'svg' })
  const trend = stats.value.trend
  chart.setOption({
    animation: false,
    color: ['#505bdf'],
    textStyle: { fontFamily: 'Segoe UI, Microsoft YaHei UI, sans-serif' },

    tooltip: {
      trigger: 'axis',
      confine: true,
      backgroundColor: '#202944',
      textStyle: { color: '#fff', fontSize: 12 },
      borderWidth: 0,
      axisPointer: { lineStyle: { color: '#9aa8ed', type: 'dashed' } },
      renderMode: 'richText',
      valueFormatter: (value: number | null) => percent(value),
    },
    grid: { left: 48, right: 15, bottom: 29, top: 22 },
    xAxis: {
      type: 'category',
      data: trend.map((t) => t.label),
      axisTick: { show: false },
      axisLabel: { formatter: (s: string) => s.slice(5), color: '#72819e' },
      axisLine: { lineStyle: { color: '#e6ebf6' } },
    },
    yAxis: {
      type: 'value',
      min: 0,
      max: Math.max(5, ...trend.map((t) => Math.ceil((t.rate || 0) / 5) * 5)),
      axisLabel: { formatter: '{value}%', color: '#72819e' },
      splitLine: { lineStyle: { color: '#e8ecf5', type: 'dashed' } },
    },
    series: [
      {
        type: 'line',
        name: '利用率',
        data: trend.map((t) => t.rate),
        symbol: 'circle',
        symbolSize: trend.length > 21 ? 5 : 8,
        showAllSymbol: true,
        emphasis: { scale: 1.5, focus: 'series' },
        lineStyle: { width: 3, color: '#515cdd' },
        itemStyle: { color: '#fff', borderWidth: 2.5, borderColor: '#515cdd' },
        areaStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: '#bbc6ff' },
            { offset: 1, color: 'rgba(229,234,255,0.11)' },
          ]),
        },
      },
    ],
  })
  chart.on('click', (params) => {
    const row = trend[params.dataIndex]
    if (row) drill(row, true)
  })
}
const ro = new ResizeObserver(() => chart?.resize())
watch(plot, (p, old) => {
  if (old) {
    ro.unobserve(old)
    chart?.dispose()
    chart = undefined
  }
  if (p) ro.observe(p)
})
onUnmounted(() => {
  ro.disconnect()
  chart?.dispose()
})
let request = 0
async function load() {
  const round = ++request
  failed.value = false
  if (!from.value || !to.value || from.value > to.value) {
    busy.value = false
    return
  }
  busy.value = true
  const params = {
    from: from.value,
    to: to.value,
    lab_id: room.value,
    device_id: device.value,
    scope: mode.value === 'ALL' ? '' : mode.value,
  }
  try {
    if (detail.value) {
      const result = await api<Page>(
        query('/admin/bookings', {
          ...params,
          page: page.value,
          size: 20,
          status: status.value,
          include_locked: locked.value,
        }),
      )
      if (round === request) data.value = result
    } else {
      const result = await api<Stats>(query('/admin/stats', params))
      if (round === request) {
        stats.value = result
        await nextTick()
        draw()
      }
    }
  } catch (e) {
    if (round === request) {
      report(e)
      failed.value = true
    }
  } finally {
    if (round === request) busy.value = false
  }
}
function drill(r: Counter, day = false) {
  // 全部设备的日趋势同时含直接预约和整室锁定，联查时需保留两类来源。
  if (day) {
    from.value = to.value = r.label
    if (!device.value && mode.value === 'DEVICE') mode.value = 'ALL'
  } else {
    room.value = r.lab_id
    device.value = r.device_id
  }
  detail.value = true
  locked.value = !!device.value
  status.value = ''
  window.scrollTo(0, 0)
}
function switchMode(m: 'ROOM' | 'DEVICE' | 'ALL') {
  mode.value = m
  if (m !== 'DEVICE') {
    device.value = 0
    locked.value = false
  }
}
function switchView(records: boolean) {
  detail.value = records
  status.value = ''
  locked.value = false
  if (!device.value) switchMode(records ? 'ALL' : 'ROOM')
}
function reset() {
  from.value = today()
  to.value = addDay(today(), 6)
  room.value = 0
  status.value = ''
  switchMode(detail.value ? 'ALL' : 'ROOM')
}
function print() {
  window.print()
}
watch([from, to, room, device, mode, detail, status, locked], () => {
  page.value = 1
  load()
})
function turn(n: number) {
  page.value = n
  load()
}
onMounted(load)
function resetDevice() {
  device.value = 0
  locked.value = false
}
</script>
<template>
  <div class="row spread title wrap reports-title">
    <div>
      <h1>{{ detail ? '预约明细' : '资源利用率' }}</h1>
      <p>按预约节次统计，实际到场情况另计。取消记录见明细。</p>
      <p v-if="!detail && from && from < addDay(today(), -27)" class="warning" role="status">
        所选日期超出默认开放记录范围。早于 {{ addDay(today(), -27) }} 的日期仅计手动开放的节次，
        历史预约请查阅预约明细。
      </p>
    </div>
    <div class="row no-print">
      <button @click="go('imports')">导入课表</button
      ><button @click="go('catalog')">维护资源</button>
      <button :disabled="busy || failed" @click="print"><Printer />打印</button>
    </div>
  </div>
  <section class="panel pad stack no-print stats-form">
    <div class="row tabs">
      <button :class="{ active: !detail }" @click="switchView(false)">
        <ChartLine />利用率分析</button
      ><button :class="{ active: detail }" @click="switchView(true)">
        <TableProperties />预约明细
      </button>
    </div>
    <div class="row wrap controls" :class="{ extended: detail || mode === 'DEVICE' }">
      <label>开始日期<input v-model="from" type="date" required /></label>
      <label>结束日期<input v-model="to" type="date" required /></label>
      <label
        >统计对象<select
          :value="mode"
          @change="
            switchMode(($event.target as HTMLSelectElement).value as 'ROOM' | 'DEVICE' | 'ALL')
          "
        >
          <option v-if="detail" value="ALL">全部</option>
          <option value="ROOM">整室</option>
          <option value="DEVICE">设备</option>
        </select></label
      >
      <label
        >实验室<select v-model.number="room" @change="resetDevice">
          <option :value="0">全部实验室</option>
          <option v-for="r in catalog.labs" :key="r.id" :value="r.id">{{ labName(r.id) }}</option>
        </select></label
      >
      <label v-if="mode === 'DEVICE'"
        >设备<select v-model.number="device" @change="locked = false">
          <option :value="0">全部设备</option>
          <option v-for="d in devices" :key="d.id" :value="d.id">{{ deviceName(d.id) }}</option>
        </select></label
      >
      <label v-if="detail"
        >预约状态<select v-model="status">
          <option value="">全部状态</option>
          <option v-for="(v, k) of statuses" :key="k" :value="k">{{ v }}</option>
        </select></label
      >
      <div class="row stats-actions">
        <button @click="reset"><RotateCcw />重置</button>
        <button class="primary" :disabled="busy" @click="load"><Search />查询</button>
      </div>
    </div>
    <label v-if="detail && device" class="check"
      ><input v-model="locked" type="checkbox" />同时列出整室预约</label
    >
  </section>
  <p v-if="!from || !to || from > to" class="warning">请输入完整日期，结束日期不得早于开始日期。</p>
  <p v-else-if="failed" class="warning">查询失败，请核对查询条件后重试。</p>
  <div v-else :class="{ loading: busy }">
    <p class="footnote">
      {{ from }} 至 {{ to }}&emsp;/&emsp;{{ title }}&emsp;/&emsp;{{
        room ? labName(room) : '全部实验室'
      }}
      {{ device ? deviceName(device) : '' }} {{ locked ? '含同实验室的整室预约' : '' }}
      {{ detail ? (status ? statuses[status] : '全部状态') + ' · 第 ' + page + ' 页' : '' }}
    </p>
    <template v-if="!detail">
      <div class="metrics" :class="{ extra: mode === 'DEVICE' }">
        <section class="panel">
          <div class="tile-icon"><ChartPie /></div>
          <small>{{ title }}利用率</small
          ><b :class="{ undefined: !total.available }">{{
            percent(
              total.available
                ? Math.round((10000 * (total.direct + total.locked)) / total.available) / 100
                : null,
            )
          }}</b>
        </section>
        <section class="panel">
          <div class="tile-icon"><CalendarClock /></div>
          <small>可约节次</small><b>{{ total.available }}</b>
        </section>
        <section class="panel">
          <div class="tile-icon"><CalendarCheck2 /></div>
          <small>直接预约节次</small><b>{{ total.direct }}</b>
        </section>
        <section v-if="mode === 'DEVICE'" class="panel">
          <div class="tile-icon"><LockKeyhole /></div>
          <small>整室锁定节次</small><b>{{ total.locked }}</b>
        </section>
      </div>
      <div class="panel top pad chart-panel">
        <div class="row spread wrap">
          <h2 class="row trend-heading">利用率趋势<small>按日汇总</small></h2>
          <small class="row compact no-print"><MousePointerClick />点击数据点查看当天明细</small>
        </div>
        <div
          ref="plot"
          class="chart"
          role="img"
          :aria-label="title + '每日利用率趋势，可切换下方每日数据查看详情'"
        ></div>
        <div class="no-trend" v-if="!busy && !stats.trend.some((t) => t.rate != null)">
          所选日期内没有可统计的节次
        </div>
      </div>
      <section class="panel top rank-panel">
        <div class="row spread wrap pad">
          <h2>{{ byDay ? '每日数据' : title + '排名' }}</h2>
          <div class="row no-print">
            <button v-if="!byDay" @click="descending = !descending">
              利用率{{ descending ? ' ↓' : ' ↑' }}</button
            ><button @click="byDay = !byDay">{{ byDay ? '查看排名' : '查看每日数据' }}</button>
          </div>
        </div>
        <div class="scroll">
          <table>
            <thead>
              <tr>
                <th>{{ byDay ? '日期' : '资源' }}</th>
                <th>直接预约</th>
                <th>整室锁定</th>
                <th>占用 / 可约（节）</th>
                <th>利用率</th>
                <th class="no-print">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="r in byDay ? stats.trend : ranked" :key="r.label">
                <td>{{ r.label }}</td>
                <td data-label="直接预约">{{ r.direct }}</td>
                <td data-label="整室锁定">{{ r.locked }}</td>
                <td data-label="占用 / 可约">{{ r.direct + r.locked }} / {{ r.available }}</td>
                <td>
                  <div class="rate-cell">
                    <span v-if="r.rate !== null" class="rate-bar" aria-hidden="true"
                      ><i :style="{ width: Math.max(0, Math.min(100, r.rate)) + '%' }"></i
                    ></span>
                    <strong>{{ percent(r.rate) }}</strong>
                  </div>
                </td>
                <td class="no-print">
                  <button class="link" @click="drill(r, byDay)">明细<ArrowUpRight /></button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
      <p class="footnote">
        可约节次扣除课程占用、停用和未开放时段。整室锁定仅计入可用设备。可约节次为 0 时不计算比率。
      </p>
    </template>
    <section v-else class="panel details-table">
      <div class="scroll">
        <table>
          <thead>
            <tr>
              <th>单号</th>
              <th>预约人</th>
              <th>资源</th>
              <th>日期与节次</th>
              <th>状态</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in data.items" :key="r.id">
              <td>#{{ r.id }}</td>
              <td>
                {{ r.name }}<small>{{ r.username }}</small>
              </td>
              <td>
                {{ labName(r.lab_id) }}<small>{{ deviceName(r.device_id) }}</small>
              </td>
              <td>
                {{ r.day }}<small>{{ slotText(r) }} · {{ clockRange(r) }}</small>
              </td>
              <td>
                <span :class="['tag', r.status]">{{ statuses[r.status] }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-if="!data.total" class="empty empty-stack"><ClipboardList />暂无符合条件的预约</div>
      <div class="pager row end wrap">
        共 {{ data.total }} 条&emsp;{{ page }} / {{ Math.ceil(data.total / 20) || 1 }}
        <button class="no-print" :disabled="page <= 1 || busy" @click="turn(page - 1)">
          上一页
        </button>
        <button
          class="no-print"
          :disabled="page * 20 >= data.total || busy"
          @click="turn(page + 1)"
        >
          下一页
        </button>
      </div>
    </section>
  </div>
</template>
