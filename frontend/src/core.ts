import { computed, reactive, ref } from 'vue'

export const roles = { ADMIN: '管理员', STUDENT: '学生', TEACHER: '教师' }
export type Role = keyof typeof roles
export type User = {
  id: number
  role: Role
  username: string
  name: string
  can_book: boolean
  enabled: boolean
}
export type Lab = { id: number; code: string; name: string; description: string; location: string }
export type Device = { id: number; code: string; name: string; description: string; lab_id: number }
export type Course = {
  id: number
  code: string
  name: string
  description: string
  lab_ids: number[]
}
export type Material = {
  id: number
  type: 'MANUAL' | 'RULE'
  title: string
  content: string
  lab_id: number
}
export type Period = { start: string; end: string }
export type Catalog = {
  periods: Period[]
  labs: Lab[]
  devices: Device[]
  courses: Course[]
  materials: Material[]
}
export const statuses = { ACTIVE: '有效', ENDED: '已结束', CANCELLED: '已取消' }
export type Booking = {
  id: number
  lab_id: number
  device_id: number | null
  day: string
  start_slot: number
  end_slot: number
  status: keyof typeof statuses
  version: number
  editable: boolean
  created_at: string
  updated_at: string
}
export const kinds = { CREATED: '预约成功', MOVED: '预约改期', CANCELLED: '预约取消' }
export type HistoryItem = { id: number; kind: keyof typeof kinds; body: string; created_at: string }
export type Message = HistoryItem & { is_read: boolean }
export const user = ref<User>()
export const admin = computed(() => user.value?.role === 'ADMIN')
export const catalog = ref<Catalog>({
  periods: [],
  labs: [],
  devices: [],
  courses: [],
  materials: [],
})
export const messages = ref<Message[]>([])
export const unread = computed(() => messages.value.filter((m) => !m.is_read).length)
export const resource = reactive({ lab: 0, device: 0 })
export const moving = ref<Booking>()
export type Suggestion = {
  lab_id: number
  device_id: number
  day: string
  start_slot: number
  end_slot: number
}
export type AssistantDraft = {
  lab_id: number
  device_id: number
  course_id: number
  day: string
  days: number
  first: number
  last: number
  length: number
  priority: string
  hints: string[]
}
export type AssistantFocus = {
  course: number
  lab: number
  device: number
  material: number
  window: Pick<AssistantDraft, 'day' | 'days' | 'first' | 'last' | 'length' | 'priority'> | null
}
export const assistantDraft = ref<AssistantDraft>()
export const assistantEntry = ref<{ focus: AssistantFocus; prompt: string }>()
export const suggestion = ref<Suggestion>()
export const startingPoint = ref<Pick<Suggestion, 'day' | 'start_slot' | 'end_slot'>>()
export const route = ref(location.hash.slice(1))
window.addEventListener('hashchange', () => {
  route.value = location.hash.slice(1)
})
export function go(name: string) {
  location.hash = name
  route.value = name
}
export function openWeek(lab: number, device = 0, booking?: Booking) {
  resource.lab = lab
  resource.device = device
  moving.value = booking
  go('week')
}
export function labName(id: number) {
  const r = catalog.value.labs.find((r) => r.id === id)
  return r ? r.code + ' · ' + r.name : '实验室 ' + id
}
export function deviceName(id?: number | null) {
  if (!id) return '整间实验室'
  const r = catalog.value.devices.find((r) => r.id === id)
  return r ? r.code + ' · ' + r.name : '设备 ' + id
}
export function stamp(date: string) {
  return date?.replace('T', ' ').slice(0, 16)
}
export function today() {
  return new Date(Date.now() + 28800000).toISOString().slice(0, 10)
}
export function addDay(date: string, n: number) {
  return new Date(Date.parse(date) + n * 86400000).toISOString().slice(0, 10)
}
export function weekday(date: string) {
  return '周' + '日一二三四五六'[new Date(date).getUTCDay()]
}
export const times = computed(() => catalog.value.periods.map((p) => p.start))
export function finish(slot: number) {
  return catalog.value.periods[slot - 1]?.end ?? '—'
}
export function clockRange(b: { start_slot: number; end_slot: number }) {
  return (times.value[b.start_slot - 1] ?? '—') + '–' + finish(b.end_slot)
}
export function slotText(b: { start_slot: number; end_slot: number }) {
  return '第 ' + b.start_slot + (b.end_slot === b.start_slot ? '' : '–' + b.end_slot) + ' 节'
}
export const notice = ref<{ text: string; error: boolean }>()
let timeout = 0
export function toast(text: string, error = false) {
  window.clearTimeout(timeout)
  notice.value = { text, error }
  timeout = window.setTimeout(
    () => {
      notice.value = undefined
    },
    error ? 6500 : 3200,
  )
}
export class ApiError extends Error {
  constructor(
    message: string,
    public status: number,
  ) {
    super(message)
  }
}
export function report(e: unknown) {
  toast(e instanceof ApiError ? e.message : '连接中断，请刷新核对原记录后再操作。', true)
}
export function query(path: string, params: Record<string, string | number | boolean>) {
  const url = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) if (v !== '') url.set(k, String(v))
  return path + '?' + url.toString()
}
export async function api<T = unknown>(path: string, body?: unknown): Promise<T> {
  const opts: RequestInit = { signal: AbortSignal.timeout(30000) }
  if (body !== undefined) {
    opts.method = 'POST'
    if (body instanceof FormData) opts.body = body
    else {
      opts.body = JSON.stringify(body)
      opts.headers = { 'Content-Type': 'application/json' }
    }
  }
  const r = await fetch('/api' + path, opts)
  const text = await r.text()
  const data = text && r.headers.get('content-type')?.includes('json') ? JSON.parse(text) : null
  if (!r.ok) {
    if (r.status === 401 && !path.startsWith('/auth/')) reset()
    const msg: Record<number, string> = {
      401: '请重新登录',
      403: '无权执行此操作',
      404: '没有找到对应记录',
      409: '该时段已被占用',
    }
    throw new ApiError(data?.message || msg[r.status] || '服务暂不可用，请稍后重试。', r.status)
  }
  return data as T
}
export function reset() {
  window.clearTimeout(timeout)
  notice.value = undefined
  user.value = undefined
  messages.value = []
  moving.value = undefined
  suggestion.value = undefined
  startingPoint.value = undefined
  assistantDraft.value = undefined
  assistantEntry.value = undefined
  resource.lab = 0
  resource.device = 0
  catalog.value = { periods: [], labs: [], devices: [], courses: [], materials: [] }
  go('')
}
let catalogRequest = 0
export async function refreshCatalog() {
  const id = user.value?.id
  const request = ++catalogRequest
  const data = await api<Catalog>('/catalog')
  if (request !== catalogRequest || !id || id !== user.value?.id) return
  if (data.periods?.length !== 10 || data.periods.some((p) => !p.start || !p.end))
    throw new ApiError('未能获取北辰校区作息，请确认服务已升级。', 500)
  catalog.value = data
  if (!data.labs.some((r) => r.id === resource.lab)) resource.lab = data.labs[0]?.id ?? 0
  if (!data.devices.some((r) => r.id === resource.device && r.lab_id === resource.lab))
    resource.device = 0
}
export async function refreshMail() {
  const id = user.value?.id
  if (!id || admin.value) return
  const data = await api<Message[]>('/messages')
  if (user.value?.id === id) messages.value = data
}
