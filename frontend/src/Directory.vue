<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import {
  Plus,
  Search,
  MapPin,
  ArrowUpRight,
  PenLine,
  LibraryBig,
  Monitor,
  BookOpen,
  Files,
  BookMarked,
  RotateCcw,
  SearchX,
} from '@lucide/vue'
import {
  api,
  admin,
  catalog,
  query,
  openWeek,
  labName,
  report,
  refreshCatalog,
  assistantEntry,
  toast,
} from './core'
import Modal from './Modal.vue'
import LabScene from './LabScene.vue'
const categoryIcons = {
  LAB: LibraryBig,
  DEVICE: Monitor,
  COURSE: BookOpen,
  MANUAL: BookMarked,
  RULE: Files,
}
function illustration(code: string) {
  switch (code.toUpperCase()) {
    case 'A301':
      return 'pc'
    case 'B201':
      return 'scope'
    case 'C101':
      return 'arm'
    default:
      return 'lab'
  }
}
const categories = {
  LAB: '实验室',
  DEVICE: '设备',
  COURSE: '课程',
  MANUAL: '操作手册',
  RULE: '管理办法',
}
const paths = {
  LAB: 'labs',
  DEVICE: 'devices',
  COURSE: 'courses',
  MANUAL: 'materials',
  RULE: 'materials',
} as const
type Category = keyof typeof categories
type Hit = { id: number; lab_id: number; type: Category; title: string; snippet: string }
const tab = ref<Category | ''>(admin.value ? 'LAB' : ''),
  q = ref(''),
  hits = ref<Hit[]>([]),
  searched = ref(false),
  busy = ref(false)
const selected = ref(0),
  detail = computed(() => catalog.value.labs.find((l) => l.id === selected.value))
const rooms = computed(() =>
  catalog.value.labs.map((l) => ({
    ...l,
    devices: catalog.value.devices.filter((d) => d.lab_id === l.id),
    courses: catalog.value.courses.filter((c) => c.lab_ids.includes(l.id)),
    materials: catalog.value.materials.filter((m) => m.lab_id === l.id),
  })),
)
const viewHits = computed(() => searched.value || (!!tab.value && tab.value !== 'LAB'))
const localHits = computed<Hit[]>(() => {
  const data = catalog.value
  if (tab.value === 'DEVICE')
    return data.devices.map((d) => ({
      type: 'DEVICE',
      id: d.id,
      lab_id: d.lab_id,
      title: d.code + ' ' + d.name,
      snippet: d.description,
    }))
  if (tab.value === 'COURSE')
    return data.courses.flatMap((c) =>
      c.lab_ids.map((lab_id) => ({
        type: 'COURSE' as const,
        id: c.id,
        lab_id,
        title: c.code + ' ' + c.name,
        snippet: c.description,
      })),
    )
  return data.materials
    .filter((m) => m.type === tab.value)
    .map((m) => ({
      type: m.type,
      id: m.id,
      lab_id: m.lab_id,
      title: m.title,
      snippet: m.content.slice(0, 115),
    }))
})
const results = computed(() => (searched.value ? hits.value : localHits.value))
let counter = 0
async function search() {
  const round = ++counter
  if (!q.value) {
    searched.value = false
    return
  }
  try {
    const data = await api<Hit[]>(query('/search', { q: q.value, type: tab.value }))
    // 检索命中的是服务器的新内容。展示详情前同步正文和所属资源。
    if (round !== counter) return
    await refreshCatalog()
    if (round === counter) {
      hits.value = data
      searched.value = true
    }
  } catch (e) {
    report(e)
  }
}
onMounted(() => refreshCatalog().catch(report))
watch(tab, search)
function clearQuery() {
  q.value = ''
  search()
}
function clear() {
  q.value = ''
  tab.value = admin.value ? 'LAB' : ''
  search()
}
const reading = ref<Hit>()
function askAssistant(type: Category, id: number, lab: number) {
  const isMaterial = type === 'MANUAL' || type === 'RULE'
  assistantEntry.value = {
    focus: {
      course: type === 'COURSE' ? id : 0,
      lab: type === 'COURSE' ? 0 : lab,
      device: type === 'DEVICE' ? id : 0,
      material: isMaterial ? id : 0,
      window: null,
    },
    prompt: isMaterial
      ? '查看这份资料'
      : type === 'COURSE'
        ? '这门课程支持哪些实验室？'
        : type === 'DEVICE'
          ? '这台设备在哪里，有什么用途？'
          : '这间实验室支持哪些课程？',
  }
  reading.value = undefined
  selected.value = 0
}
function itemText(hit: Hit) {
  const data = catalog.value
  if (hit.type === 'LAB') return data.labs.find((l) => l.id === hit.id)?.description
  if (hit.type === 'DEVICE') return data.devices.find((d) => d.id === hit.id)?.description
  if (hit.type === 'COURSE') return data.courses.find((c) => c.id === hit.id)?.description
  return data.materials.find((m) => m.id === hit.id)?.content
}
function newForm() {
  return {
    id: 0,
    lab_id: catalog.value.labs[0]?.id || 0,
    lab_ids: [] as number[],
    name: '',
    description: '',
    code: '',
    location: '',
    title: '',
    content: '',
  }
}
const editing = ref<Category>(),
  form = ref(newForm())
const material = computed(() => editing.value === 'MANUAL' || editing.value === 'RULE')
function edit(type: Category, id = 0) {
  const data = catalog.value
  const old = id ? data[paths[type]].find((r) => r.id === id) : undefined
  form.value = { ...newForm(), ...old }
  form.value.lab_ids = [...form.value.lab_ids]
  editing.value = type
}
async function save() {
  if (!editing.value || busy.value) return
  const kind = editing.value
  const { id, code, name, description, lab_id, lab_ids, location, title, content } = form.value
  if (kind === 'COURSE' && !lab_ids.length) {
    toast('请至少勾选一个实验室', true)
    return
  }
  const body = material.value
    ? { id, lab_id, type: kind, title, content }
    : {
        id,
        code,
        name,
        description,
        ...(kind === 'LAB' ? { location } : kind === 'COURSE' ? { lab_ids } : { lab_id }),
      }
  busy.value = true
  try {
    await api('/admin/' + paths[kind], body)
    editing.value = undefined
    await refreshCatalog()
    await search()
    toast('目录已更新')
  } catch (e) {
    report(e)
  } finally {
    busy.value = false
  }
}
function showSource() {
  if (!reading.value) return
  selected.value = reading.value.lab_id
  reading.value = undefined
}
</script>
<template>
  <div class="row spread wrap title">
    <div>
      <h1>{{ admin ? '资源管理' : '资源检索' }}</h1>
      <p>查询实验室、设备与课程，检索手册和管理办法。</p>
    </div>
    <button v-if="admin && tab" class="primary" @click="edit(tab)">
      <Plus />新增{{ categories[tab] }}
    </button>
  </div>
  <section class="panel pad stack catalog-filter">
    <form class="row catalog-form" role="search" @submit.prevent="search">
      <div class="search-box grow">
        <Search />
        <input
          v-model.trim="q"
          aria-label="检索关键词"
          type="search"
          placeholder="搜索名称、编号或资料正文"
          @input="!($event.target as HTMLInputElement).value && clearQuery()"
        />
      </div>
      <button class="primary">检索</button>
      <button type="button" aria-label="重置" @click="clear"><RotateCcw /><span>重置</span></button>
    </form>
    <div class="row wrap tabs" role="group" aria-label="资源类型">
      <button v-if="!admin" :aria-pressed="!tab" :class="{ active: !tab }" @click="tab = ''">
        全部
      </button>
      <button
        v-for="(v, k) in categories"
        :key="k"
        :aria-pressed="tab === k"
        :class="{ active: tab === k }"
        @click="tab = k"
      >
        <component :is="categoryIcons[k]" />{{ v }}
      </button>
    </div>
  </section>
  <template v-if="!viewHits">
    <div class="row results-summary">
      <h2>实验室一览</h2>
      <small>共 {{ rooms.length }} 间</small>
    </div>
    <div v-if="!rooms.length" class="empty panel"><LibraryBig /> 暂无实验室</div>
    <div class="cards">
      <section v-for="r in rooms" :key="r.id" class="panel room">
        <div :class="['room-art', 'art-' + illustration(r.code)]">
          <LabScene :unit="illustration(r.code)" />
          <div class="room-code">
            <small>实验室编号</small><strong>{{ r.code }}</strong>
          </div>
        </div>
        <div class="room-detail">
          <div>
            <h2>{{ r.name }}</h2>
            <p v-if="r.location" class="row compact"><MapPin />{{ r.location }}</p>
          </div>
          <div class="grow words">{{ r.description || '暂无实验室介绍' }}</div>
          <div class="room-meta">
            <span
              ><b>{{ r.devices.length }}</b> 台设备</span
            >
            <span
              ><b>{{ r.courses.length }}</b> 门课程</span
            >
            <span
              ><b>{{ r.materials.length }}</b> 份资料</span
            >
          </div>
          <div class="row equal">
            <button @click="selected = r.id">查看详情</button>
            <button v-if="admin" @click="edit('LAB', r.id)"><PenLine />编辑</button>
            <button v-else class="primary" @click="openWeek(r.id)">预约周表<ArrowUpRight /></button>
          </div>
        </div>
      </section>
    </div>
  </template>
  <section v-else class="panel pad top search-results">
    <div class="row">
      <h2>{{ searched ? '检索结果' : '资源列表' }}</h2>
      <span class="dim" aria-live="polite">共 {{ results.length }} 条</span>
    </div>
    <div v-if="!results.length" class="empty empty-stack">
      <SearchX /><span>没有匹配的资源，请试试其他关键词。</span
      ><button class="link" @click="clear">重置条件</button>
    </div>
    <div
      v-for="r in results"
      :key="r.type + '-' + r.id + '-' + r.lab_id"
      class="item row search-hit"
    >
      <div class="tile-icon"><component :is="categoryIcons[r.type]" /></div>
      <div class="grow">
        <small>{{ categories[r.type] }} / {{ labName(r.lab_id) }}</small>
        <h3>{{ r.title }}</h3>
        <p v-if="r.snippet" class="words">{{ r.snippet }}</p>
      </div>
      <div class="row compact hit-actions">
        <button @click="reading = r">查看内容</button>
        <button v-if="admin" @click="edit(r.type, r.id)"><PenLine />编辑</button>
        <button v-else @click="openWeek(r.lab_id, r.type === 'DEVICE' ? r.id : 0)">
          预约周表<ArrowUpRight />
        </button>
      </div>
    </div>
  </section>
  <Modal v-if="detail" wide :title="labName(detail.id)" @close="selected = 0">
    <p>{{ detail.location }} · {{ detail.description }}</p>
    <h3>支持课程</h3>
    <div
      v-for="c in catalog.courses.filter((c) => c.lab_ids.includes(selected))"
      :key="c.id"
      class="item"
    >
      <strong>{{ c.code }}&emsp;{{ c.name }}</strong>
      <p>{{ c.description }}</p>
      <button v-if="!admin" class="link" @click="askAssistant('COURSE', c.id, selected)">
        问预约助手
      </button>
    </div>
    <h3>实验设备</h3>
    <div
      v-for="d in catalog.devices.filter((d) => d.lab_id === selected)"
      :key="d.id"
      class="item row spread wrap"
    >
      <div>
        <strong>{{ d.code }}&emsp;{{ d.name }}</strong>
        <p>{{ d.description }}</p>
      </div>
      <div v-if="!admin" class="row wrap">
        <button class="link" @click="askAssistant('DEVICE', d.id, selected)">问预约助手</button>
        <button @click="openWeek(selected, d.id)">预约此设备</button>
      </div>
    </div>
    <h3>手册与管理办法</h3>
    <details
      v-for="m in catalog.materials.filter((m) => m.lab_id === selected)"
      :key="m.id"
      class="item"
    >
      <summary>{{ m.title }}</summary>
      <p class="words">{{ m.content }}</p>
      <button v-if="!admin" class="link" @click="askAssistant(m.type, m.id, m.lab_id)">
        问预约助手
      </button>
    </details>
  </Modal>
  <Modal v-if="reading" :title="reading.title" @close="reading = undefined">
    <small>{{ categories[reading.type] }} · {{ labName(reading.lab_id) }}</small>
    <p class="words">{{ itemText(reading) || reading.snippet || '暂无说明' }}</p>
    <div class="row wrap">
      <button @click="showSource">查看所属实验室</button>
      <button
        v-if="!admin"
        class="primary"
        @click="askAssistant(reading.type, reading.id, reading.lab_id)"
      >
        问预约助手
      </button>
    </div>
  </Modal>
  <Modal
    v-if="editing"
    :title="(form.id ? '编辑' : '新增') + categories[editing]"
    @close="!busy && (editing = undefined)"
  >
    <form class="stack" @submit.prevent="save">
      <label v-if="editing === 'DEVICE' || material"
        >所属实验室<select v-model.number="form.lab_id" required>
          <option v-for="r in catalog.labs" :key="r.id" :value="r.id">{{ labName(r.id) }}</option>
        </select></label
      >
      <template v-if="material">
        <label>标题<input v-model.trim="form.title" required maxlength="120" /></label>
        <label
          >正文<textarea v-model.trim="form.content" required rows="8" maxlength="16000"></textarea>
        </label>
      </template>
      <template v-else>
        <label
          >编号<input
            v-model.trim="form.code"
            required
            maxlength="32"
            pattern="[A-Za-z0-9_\-]+"
            title="使用字母、数字、下划线或短横线"
        /></label>
        <label>名称<input v-model.trim="form.name" required maxlength="100" /></label>
        <label v-if="editing === 'LAB'"
          >位置<input v-model.trim="form.location" required maxlength="120"
        /></label>
        <div v-if="editing === 'COURSE'" class="stack tight">
          <strong>支持该课程的实验室</strong>
          <label v-for="r in catalog.labs" :key="r.id" class="check"
            ><input v-model="form.lab_ids" type="checkbox" :value="r.id" />{{
              labName(r.id)
            }}</label
          >
        </div>
        <label
          >说明<textarea v-model.trim="form.description" rows="4" maxlength="1000"></textarea>
        </label>
      </template>
      <button class="primary" :disabled="busy">保存</button>
    </form>
  </Modal>
</template>
