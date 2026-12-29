<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import {
  Sparkles,
  X,
  Plus,
  BookOpen,
  ChevronRight,
  Copy,
  Check,
  ArrowUp,
  History,
  FlaskConical,
  BookOpenCheck,
  CalendarDays,
  ListChecks,
  Trash2,
  CalendarSearch,
  ArrowLeft,
  RotateCw,
} from '@lucide/vue'
import {
  api,
  ApiError,
  catalog,
  clockRange,
  slotText,
  go,
  user,
  assistantDraft,
  assistantEntry,
  type AssistantDraft,
  type AssistantFocus,
} from './core'
import { target, type Candidate } from './allocation'

type Reading = { kind: string; title: string; excerpt: string }
type Answer = {
  answer: string
  focus: AssistantFocus
  sources: Reading[]
  followups: string[]
  slots: Candidate[]
  page: string
  draft: AssistantDraft | null
}
type Turn = { id: number; question: string; reply?: Answer; error?: string }
type Thread = { id: number; focus: AssistantFocus; turns: Turn[]; text: string }

let count = 0,
  closed = false
const account = user.value?.id
function blank(
  focus: AssistantFocus = { course: 0, lab: 0, device: 0, material: 0, window: null },
): Thread {
  return { id: ++count, focus, turns: [], text: '' }
}
const current = ref<Thread>(blank())
const past = ref<Thread[]>([])
const showPast = ref(false),
  busy = ref(false),
  copied = ref(0),
  copyError = ref(0)
const windowRef = ref<HTMLDialogElement>(),
  composer = ref<HTMLTextAreaElement>(),
  feed = ref<HTMLElement>()
const context = computed(() => current.value.focus)
const subject = computed(() => catalog.value.courses.find((c) => c.id === context.value.course))
const doc = computed(() => catalog.value.materials.find((m) => m.id === context.value.material))
const device = computed(() => catalog.value.devices.find((d) => d.id === context.value.device))
const lab = computed(() => catalog.value.labs.find((l) => l.id === context.value.lab))
const title = computed(
  () => doc.value?.title || device.value?.name || subject.value?.name || lab.value?.name || '',
)
const prompts = computed(() => {
  if (doc.value) return ['查看这份资料', '这间实验室支持哪些课程？', '这间实验室有哪些设备？']
  if (device.value) return ['明天下午帮我约它两节', '它在哪个实验室？', '这间实验室的规定']
  if (subject.value)
    return ['这门课程支持哪些实验室？', '明天下午这门课程需要整室两节', '怎么改期？']
  if (lab.value) return ['这间实验室支持哪些课程？', '有哪些设备？', '明天下午预约这里整室两节']
  return [
    '明天下午找 D07 连续两节',
    '想观察波形，帮我找设备',
    '北辰校区每节课的作息时间？',
    '我的预约怎么改期？',
  ]
})
const shortcuts = computed(() => [
  {
    icon: CalendarSearch,
    name: '找时段',
    question: device.value
      ? '明天下午帮我约它两节'
      : lab.value
        ? '明天下午预约这里整室两节'
        : subject.value
          ? '明天下午这门课程需要整室两节'
          : '明天下午有哪些实验室可以连约两节？',
  },
  {
    icon: BookOpenCheck,
    name: '查资料',
    question: doc.value
      ? '查看这份资料'
      : device.value || lab.value || subject.value
        ? '查看操作手册'
        : '帮我找数字示波器的手册',
  },
  { icon: ListChecks, name: '看规则', question: '预约冲突怎么办？' },
])
const pageLabels = new Map([
  ['catalog', '查看资源目录'],
  ['bookings', '我的预约'],
  ['messages', '站内信'],
  ['assist', '时段推荐'],
])
function openPage(name: string) {
  if (user.value?.id !== account || !pageLabels.has(name)) return
  hide()
  go(name)
}
const nextIdeas = computed(() => current.value.turns.at(-1)?.reply?.followups ?? [])
function bottom() {
  nextTick(() => {
    if (feed.value) feed.value.scrollTop = feed.value.scrollHeight
  })
}
function toggleHistory() {
  showPast.value = !showPast.value
  bottom()
}
function open() {
  const d = windowRef.value
  showPast.value = false
  if (d && !d.open) d.showModal()
  nextTick(() => {
    if (window.innerWidth > 600) composer.value?.focus()
  })
  bottom()
}
function hide() {
  windowRef.value?.close()
}
function fresh(focus?: AssistantFocus) {
  if (current.value.turns.length) past.value = [current.value, ...past.value].slice(0, 7)
  current.value = blank(focus)
  showPast.value = false
  bottom()
}
function restore(t: Thread) {
  const rest = past.value.filter((s) => s.id !== t.id)
  if (current.value.turns.length) rest.unshift(current.value)
  past.value = rest
  current.value = t
  showPast.value = false
  bottom()
}
function chooseLab(e: Event) {
  const id = Number((e.target as HTMLSelectElement).value)
  fresh({ course: 0, lab: id, device: 0, material: 0, window: null })
}
function clearAll() {
  past.value = []
  current.value = blank()
  showPast.value = false
}
watch(
  assistantEntry,
  (entry) => {
    if (!entry) return
    fresh(entry.focus)
    current.value.text = entry.prompt
    assistantEntry.value = undefined
    nextTick(open)
  },
  { immediate: true },
)
onUnmounted(() => {
  closed = true
  clearAll()
})

async function ask(text?: string) {
  const thread = current.value
  const q = (text ?? thread.text).trim()
  if (!q || q.length > 240 || busy.value || account !== user.value?.id) return
  const id = ++count
  thread.turns.push({ id, question: q })
  if (thread.turns.length > 40) thread.turns.shift()
  const row = thread.turns.at(-1)!
  thread.text = ''
  busy.value = true
  bottom()
  try {
    const r = await api<Answer>('/assistant/ask', { question: q, focus: thread.focus })
    if (closed || user.value?.id !== account) return
    row.reply = r
    thread.focus = r.focus
  } catch (e) {
    row.error = e instanceof ApiError ? e.message : '暂时没有收到回复，请稍后重试。'
  } finally {
    busy.value = false
    if (current.value.id === thread.id) {
      await nextTick()
      const t = feed.value?.querySelector<HTMLElement>('[data-turn="' + id + '"]')
      if (t && feed.value) feed.value.scrollTop = t.offsetTop - 10
      if (window.innerWidth > 600 && windowRef.value?.open)
        composer.value?.focus({ preventScroll: true })
    }
  }
}
function enter(e: KeyboardEvent) {
  if (!e.isComposing && !e.shiftKey) {
    e.preventDefault()
    ask()
  }
}
async function copy(turn: Turn) {
  if (!turn.reply) return
  try {
    await navigator.clipboard.writeText(turn.reply.answer)
    copied.value = turn.id
    copyError.value = 0
    setTimeout(() => {
      if (copied.value === turn.id) copied.value = 0
    }, 1800)
  } catch {
    copyError.value = turn.id
  }
}
function apply(d: AssistantDraft) {
  if (account !== user.value?.id || !user.value?.can_book) return
  assistantDraft.value = { ...d }
  hide()
  go('assist')
}
function blocks(s: string) {
  return s.split(/\n{2,}/)
}
</script>
<template>
  <button
    class="assistant-launch no-print"
    aria-haspopup="dialog"
    aria-label="预约助手"
    title="打开预约助手"
    @click="open"
  >
    <span><Sparkles /></span><b>预约助手</b>
  </button>
  <dialog ref="windowRef" class="assistant no-print" aria-label="预约助手" @click.self="hide">
    <div class="frame">
      <div class="assistant-head">
        <div class="identity">
          <span class="sigil"><Sparkles /></span>
          <div>
            <strong>预约助手</strong
            ><small>{{ showPast ? '本页最近对话' : title || '查资源 · 找时段 · 问规则' }}</small>
          </div>
        </div>
        <div class="row compact">
          <button
            class="icon"
            :aria-label="showPast ? '返回对话' : '最近对话'"
            :title="showPast ? '返回对话' : '最近对话'"
            @click="toggleHistory"
          >
            <component :is="showPast ? ArrowLeft : History" />
          </button>
          <button class="icon" title="新建对话" aria-label="新建对话" @click="fresh()">
            <Plus />
          </button>
          <button class="icon" title="关闭预约助手" aria-label="关闭预约助手" @click="hide">
            <X />
          </button>
        </div>
      </div>
      <template v-if="showPast">
        <div class="previous">
          <div class="row spread wrap">
            <h2>最近对话</h2>
            <button class="link" @click="clearAll"><Trash2 />清空</button>
          </div>
          <p>记录只保留在当前页面，刷新或退出即清空。最多保留 8 组对话。</p>
          <button
            v-for="item in [current, ...past].filter((t) => t.turns.length)"
            :key="item.id"
            class="past"
            @click="restore(item)"
          >
            <BookOpen /><span>{{ item.turns[0].question }}</span
            ><small>{{ item.turns.length }} 轮</small>
          </button>
          <div v-if="!past.length && !current.turns.length" class="empty">还没有对话</div>
        </div>
      </template>
      <template v-else>
        <div class="choose">
          <label
            ><FlaskConical /><select
              :value="context.lab"
              aria-label="选择实验室"
              @change="chooseLab"
            >
              <option :value="0">全部实验室</option>
              <option v-for="c in catalog.labs" :key="c.id" :value="c.id">
                {{ c.code }} · {{ c.name }}
              </option>
            </select></label
          >
          <button v-if="title" class="link" @click="fresh()">清除条件</button>
        </div>
        <div ref="feed" class="feed" aria-live="polite">
          <div v-if="!current.turns.length" class="intro">
            <div class="cover">
              <svg width="108" height="106" viewBox="0 0 108 106" aria-hidden="true">
                <ellipse
                  cx="54"
                  cy="57"
                  rx="51"
                  ry="33"
                  transform="rotate(-25 54 57)"
                  fill="none"
                  stroke="#829fff"
                  stroke-dasharray="3 4"
                />
                <g
                  transform="rotate(-7 54 55)"
                  stroke="#4658c3"
                  stroke-width="2.4"
                  stroke-linejoin="round"
                  stroke-linecap="round"
                >
                  <rect x="22" y="25" width="64" height="60" rx="11" fill="#b0bdfd" />
                  <rect x="18" y="20" width="64" height="60" rx="11" fill="#fff" />
                  <path d="M18 39H82M34 14V27M66 14V27" fill="none" />
                  <path
                    d="M32 52h5m10 0h5m10 0h5M32 64h5m10 0h5"
                    stroke="#99aaf0"
                    stroke-width="4"
                  />
                  <circle cx="75" cy="71" r="17" fill="#5661df" />
                  <path d="M67 71l6 5 10-11" stroke="white" fill="none" stroke-width="3" />
                </g>
                <path d="M87 5Q87 16 98 16Q87 17 87 28Q86 17 76 16Q86 15 87 5Z" fill="#ffba54" />
                <circle cx="13" cy="69" r="3.5" fill="#42c2bd" />
              </svg>
              <h2>今天想预约什么？</h2>
              <p>
                {{
                  title
                    ? '已选择「' + title + '」，可以接着查资料或找时段。'
                    : '说说想用的设备或要上的课，我帮你找空档。'
                }}
              </p>
            </div>
            <div class="shortcuts">
              <button
                v-for="a in shortcuts"
                :key="a.name"
                :disabled="busy"
                @click="ask(a.question)"
              >
                <component :is="a.icon" />{{ a.name }}
              </button>
            </div>
            <h3>试试这样问</h3>
            <button class="idea" v-for="p in prompts" :key="p" :disabled="busy" @click="ask(p)">
              {{ p }}<ChevronRight />
            </button>
          </div>
          <div v-for="turn in current.turns" :key="turn.id" class="turn" :data-turn="turn.id">
            <div class="question">{{ turn.question }}</div>
            <div class="by">
              <span class="sigil"><Sparkles /></span>预约助手
              <button
                v-if="turn.reply"
                class="icon copy"
                aria-label="复制回复"
                title="复制回复"
                @click="copy(turn)"
              >
                <component :is="copied === turn.id ? Check : Copy" />{{
                  copied === turn.id ? '已复制' : copyError === turn.id ? '请手动复制' : ''
                }}
              </button>
            </div>
            <div v-if="turn.error" class="reply">
              <p>{{ turn.error }}</p>
              <button class="link" :disabled="busy" @click="ask(turn.question)">
                <RotateCw />重试
              </button>
            </div>
            <div v-else-if="turn.reply" class="reply">
              <p v-for="(line, i) in blocks(turn.reply.answer)" :key="i" class="text">{{ line }}</p>
              <button
                v-if="pageLabels.has(turn.reply.page)"
                class="link jump"
                @click="openPage(turn.reply.page)"
              >
                {{ pageLabels.get(turn.reply.page) }}<ChevronRight />
              </button>
              <div v-if="turn.reply.draft" class="slotcard">
                <strong class="row compact"><CalendarDays />{{ target(turn.reply.draft) }}</strong>
                <p>
                  {{ turn.reply.draft.day }} 起 {{ turn.reply.draft.days }} 天内 · 第
                  {{ turn.reply.draft.first }}–{{ turn.reply.draft.last }} 节中连续
                  {{ turn.reply.draft.length }} 节
                </p>
                <ol v-if="turn.reply.slots.length" class="times">
                  <li v-for="(slot, j) in turn.reply.slots" :key="j">
                    <div class="candidate-time">
                      <span>{{ slot.day }} · {{ slotText(slot) }}</span>
                      <b>{{ clockRange(slot) }}</b>
                    </div>
                    <small
                      v-if="
                        slot.lab_id !== turn.reply.draft.lab_id ||
                        slot.device_id !== turn.reply.draft.device_id
                      "
                      >{{ target(slot) }}</small
                    >
                  </li>
                </ol>
                <button
                  class="primary"
                  :disabled="!user?.can_book"
                  @click="apply(turn.reply.draft)"
                >
                  带入时段推荐<ChevronRight />
                </button>
              </div>
              <details v-if="turn.reply.sources.length" class="sources">
                <summary>
                  <BookOpen />相关资料 · {{ turn.reply.sources.length }} 份<ChevronRight />
                </summary>
                <div v-for="s in turn.reply.sources" :key="s.kind + s.title" class="reference">
                  <small>{{ s.kind }}</small>
                  <strong>{{ s.title }}</strong>
                  <p>{{ s.excerpt }}</p>
                </div>
              </details>
            </div>
            <div v-else class="reply looking">正在查询<span></span><span></span><span></span></div>
          </div>
          <div class="follow" v-if="!busy && nextIdeas.length">
            <button v-for="suggestion in nextIdeas" :key="suggestion" @click="ask(suggestion)">
              {{ suggestion }}<ChevronRight />
            </button>
          </div>
        </div>
        <div class="compose">
          <form @submit.prevent="ask()">
            <textarea
              ref="composer"
              v-model="current.text"
              rows="2"
              maxlength="240"
              placeholder="问时段、设备或预约规则…"
              aria-label="预约问题"
              @keydown.enter="enter"
            />
            <div class="row spread">
              <small>{{
                current.text.length
                  ? current.text.length + ' / 240'
                  : 'Enter 发送 · Shift + Enter 换行'
              }}</small>
              <button
                class="primary send"
                aria-label="发送问题"
                :disabled="busy || !current.text.trim() || current.text.length > 240"
              >
                <ArrowUp />
              </button>
            </div>
          </form>
          <small>仅查询站内信息，预约需你确认。请勿输入个人信息。</small>
        </div>
      </template>
    </div>
  </dialog>
</template>
<style scoped src="./assistant.css"></style>
