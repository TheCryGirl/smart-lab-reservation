import { catalog, slotText, type Suggestion } from './core'

export type Need = {
  lab_id: number
  device_id: number
  course_id: number
  first: number
  last: number
  length: number
}
export function need(lab = 0, device = 0, first = 1, last = 10, length = 2, course = 0): Need {
  return { lab_id: lab, device_id: device, course_id: course, first, last, length }
}
export type Candidate = Suggestion & { lost_pairs: number; delay: number }
export type Blockers = Record<string, number>
export type Matches = {
  choices: Candidate[]
  feasible: number
  blocked: Blockers
  pairs_before: number
  as_of: string
}
export type Plan = {
  assigned: (Candidate | null)[]
  accepted: number
  periods: number
  lost_pairs: number
  delay: number
}
export type Decision = {
  plans: { sequential: Plan; optimized: Plan; exact: boolean; nodes: number; limit: number }
  feasible: number[]
  blocked: Blockers[]
  pairs_before: number
  as_of: string
}
export function invalid(n: Need) {
  return n.first < 1 || n.last > 10 || n.length < 1 || n.length > n.last - n.first + 1
}
export function target(n: Pick<Need, 'lab_id' | 'device_id'>) {
  const room = catalog.value.labs.find((x) => x.id === n.lab_id)
  const device = catalog.value.devices.find((x) => x.id === n.device_id)
  return (room?.code ?? '不限房间') + (device ? ' · ' + device.code + ' ' + device.name : ' · 整室')
}
export function describe(c: Candidate | null) {
  return c ? target(c) + ' ' + slotText(c) : '未排入'
}
export function blockedText(reasons: Blockers) {
  return Object.entries(reasons)
    .map(([name, count]) => name + ' × ' + count)
    .join('、')
}
export const gapNote =
  '每个资源相邻两节都可约，计 1 个连约窗口。整室和各设备分别计数，同一窗口只扣一次。这个数字衡量后续选择空间，不等于到场率或实际利用率。'
