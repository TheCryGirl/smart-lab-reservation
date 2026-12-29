<script setup lang="ts">
import { computed, ref } from 'vue'
import { FileSpreadsheet, Download } from '@lucide/vue'
import { api, report } from './core'
const names = { OK: '成功', DUPLICATE: '重复', INVALID: '格式错误', CONFLICT: '冲突' }
type Result = keyof typeof names
type Batch = {
  batch_id: number | string
  counts: Record<Result, number>
  rows: { row_no: number; result: Result; reason: string }[]
}
const file = ref<File>(),
  batch = ref<Batch>(),
  busy = ref(false),
  done = ref(false),
  filter = ref('')
const rows = computed(() =>
  batch.value?.rows.filter((r) => !filter.value || r.result === filter.value),
)
function change(e: Event) {
  file.value = (e.target as HTMLInputElement).files?.[0]
  batch.value = undefined
  done.value = false
}
async function run(confirm: boolean) {
  if (!file.value || busy.value) return
  busy.value = true
  try {
    const data = new FormData()
    data.append('file', file.value)
    batch.value = confirm
      ? await api<Batch>('/admin/import', { batch_id: batch.value?.batch_id })
      : await api<Batch>('/admin/preview', data)
    done.value = confirm
    filter.value = ''
  } catch (e) {
    report(e)
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="title row spread wrap">
    <div>
      <h1>课表导入</h1>
      <p>上传单表 XLSX 文件，预检通过后确认写入。已生效的预约不会被覆盖。</p>
    </div>
    <a class="button" href="/api/admin/template" download><Download />下载模板</a>
  </div>
  <div class="panel pad stack">
    <div class="row">
      <div class="badge"><FileSpreadsheet /></div>
      <div>
        <h2>选择课表</h2>
        <p>
          按模板填写室号、课程号、日期、起止节次和所需设备。编号请使用文本格式，每次最多 200 行、1
          MB。
        </p>
      </div>
    </div>
    <div class="row wrap">
      <input
        type="file"
        aria-label="课表文件"
        accept=".xlsx"
        :disabled="busy"
        @change="change"
      /><button :disabled="!file || busy" class="primary" @click="run(false)">开始预检</button>
    </div>
  </div>
  <section v-if="batch" class="panel top">
    <div class="pad stack">
      <div class="row spread wrap">
        <div>
          <h2 aria-live="polite">{{ done ? '正式导入结果' : '预检结果 · 尚未写入' }}</h2>
          <p>批次 {{ batch.batch_id }}&emsp;共 {{ batch.rows.length }} 行</p>
        </div>
        <button
          v-if="!done"
          :disabled="busy || !batch.rows.length"
          class="primary"
          @click="run(true)"
        >
          确认导入并重新校验
        </button>
      </div>
      <div class="row wrap">
        <button :class="{ active: !filter }" @click="filter = ''">全部</button>
        <button
          v-for="(name, key) in names"
          :key="key"
          :class="{ active: filter === key }"
          @click="filter = key"
        >
          {{ !done && key === 'OK' ? '可导入' : name }}&emsp;{{ batch.counts[key] || 0 }}
        </button>
      </div>
    </div>
    <div class="scroll">
      <table>
        <thead>
          <tr>
            <th>行号</th>
            <th>处理结果</th>
            <th>详细说明</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="r in rows" :key="r.row_no">
            <td>{{ r.row_no }}</td>
            <td>
              <span :class="['tag', r.result]">{{
                !done && r.result === 'OK' ? '可导入' : names[r.result]
              }}</span>
            </td>
            <td class="words">{{ r.reason || '—' }}</td>
          </tr>
        </tbody>
      </table>
    </div>
    <div v-if="!rows?.length" class="empty">暂无对应数据行</div>
  </section>
</template>
