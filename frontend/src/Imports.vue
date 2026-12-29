<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import {
  FileSpreadsheet,
  Download,
  UploadCloud,
  ClipboardList,
  Check,
  X,
  FileCheck2,
  ArrowRight,
  LoaderCircle,
  Info,
} from '@lucide/vue'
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
const upload = ref<HTMLInputElement>()
const dragging = ref(false)
const resultBox = ref<HTMLElement>()
const inputProblem = ref('')
const stage = computed(() => (done.value ? 3 : batch.value ? 2 : 1))
function choose(next?: File) {
  if (busy.value) return
  inputProblem.value = ''
  if (upload.value) upload.value.value = ''
  file.value = next
  batch.value = undefined
  done.value = false
  filter.value = ''
}
function drop(e: DragEvent) {
  dragging.value = false
  if (busy.value) return
  const files = e.dataTransfer?.files
  if (!files?.length) return
  if (files.length !== 1) {
    inputProblem.value = '一次只能选择一份课表，请重新拖入单个文件。'
    return
  }
  choose(files[0])
}
function change(e: Event) {
  const next = (e.target as HTMLInputElement).files?.[0]
  if (next) choose(next)
}
async function run(confirm: boolean) {
  if (!file.value || busy.value) return
  busy.value = true
  inputProblem.value = ''
  try {
    const data = new FormData()
    data.append('file', file.value)
    batch.value = confirm
      ? await api<Batch>('/admin/import', { batch_id: batch.value?.batch_id })
      : await api<Batch>('/admin/preview', data)
    done.value = confirm
    filter.value = ''
    await nextTick()
    resultBox.value?.scrollIntoView({ block: 'nearest' })
  } catch (e) {
    report(e)
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="title row spread wrap import-title">
    <div>
      <h1>课表导入</h1>
      <p>上传单表 XLSX 文件，预检通过后确认写入。已生效的预约不会被覆盖。</p>
    </div>
    <a class="button" href="/api/admin/template" download><Download />下载模板</a>
  </div>
  <div class="panel stack import-panel">
    <ol class="import-steps" aria-label="课表导入进度">
      <li
        v-for="(label, i) in ['选择课表', '预检数据', '确认导入']"
        :key="label"
        :aria-current="stage === i + 1 ? 'step' : undefined"
        :class="{ current: stage === i + 1, complete: stage > i + 1 || done }"
      >
        <b
          ><Check v-if="stage > i + 1 || done" /><template v-else>{{ i + 1 }}</template></b
        >
        {{ done && i === 2 ? '导入完成' : label }}
      </li>
    </ol>
    <div class="upload-layout">
      <div class="stack">
        <label
          class="drop-zone"
          :class="{ dragging, chosen: !!file, busy }"
          @dragover.prevent="dragging = true"
          @dragleave="dragging = false"
          @drop.prevent="drop"
        >
          <input
            ref="upload"
            type="file"
            aria-label="课表文件"
            accept=".xlsx"
            :disabled="busy"
            @change="change"
          />
          <span class="file-tile"
            ><component :is="done ? FileCheck2 : file ? FileSpreadsheet : UploadCloud"
          /></span>
          <strong>{{ file?.name || '点击选择课表，或拖放文件到这里' }}</strong>
          <small v-if="file">{{ (file.size / 1024).toFixed(1) }} KB · 点击更换文件</small>
          <small v-else>单个 .xlsx 文件，最大 1 MB</small>
        </label>
        <div v-if="inputProblem" role="alert" class="warning">{{ inputProblem }}</div>
        <div class="row spread wrap import-buttons">
          <button v-if="file" class="link" :disabled="busy" @click="choose()">
            <X />{{ done ? '清空并继续' : '移除文件' }}
          </button>
          <button v-if="!done" :disabled="!file || busy" class="primary" @click="run(false)">
            <LoaderCircle v-if="busy" class="rotating" /><ArrowRight v-else />{{
              busy ? '处理中…' : batch ? '重新预检' : '开始预检'
            }}
          </button>
        </div>
      </div>
      <section class="import-how">
        <h2 class="row"><ClipboardList />填写要求</h2>
        <ul>
          <li>使用下载的模板，每次最多上传 200 行数据。</li>
          <li>填写室号、课程号、日期、起止节次与所需设备。编号使用文本格式。</li>
          <li>北辰校区每天 10 节，按第 1 至 10 节的编号填写。</li>
        </ul>
        <div class="row"><Info />预检只检查文件和冲突，确认导入才会写入课表。</div>
      </section>
    </div>
  </div>
  <section v-if="batch" class="panel top import-result">
    <div ref="resultBox" class="pad stack">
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
