<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { api, report, toast, roles, type User } from './core'
import { Search, RotateCcw, UserRoundSearch, Check, Eye } from '@lucide/vue'
import Modal from './Modal.vue'
const records = ref<User[]>([]),
  edit = ref<User>()
const page = ref(1),
  term = ref(''),
  role = ref(''),
  busy = ref(false)
const matches = computed(() =>
  records.value.filter(
    (u) =>
      (!role.value || u.role === role.value) &&
      (u.username + u.name).toLowerCase().includes(term.value.toLowerCase()),
  ),
)
const limit = computed(() => Math.max(1, Math.ceil(matches.value.length / 12)))
watch([term, role], () => {
  page.value = 1
})
async function load() {
  try {
    records.value = (await api<User[]>('/admin/users')).filter((u) => u.role !== 'ADMIN')
    page.value = Math.min(page.value, limit.value)
  } catch (e) {
    report(e)
  }
}
async function save() {
  if (!edit.value || busy.value) return
  const { id, name, role, can_book, enabled } = edit.value
  busy.value = true
  try {
    await api('/admin/users/' + id, { name, role, can_book: !!can_book, enabled: !!enabled })
    edit.value = undefined
    toast('权限已更新')
    await load()
  } catch (e) {
    report(e)
  } finally {
    busy.value = false
  }
}
onMounted(load)
function resetFilters() {
  term.value = ''
  role.value = ''
}
</script>
<template>
  <div class="title">
    <h1>师生权限</h1>
    <p>管理师生资料与预约资格。姓名和身份变更须通过名册校验。</p>
  </div>
  <section class="panel people">
    <div class="toolbar">
      <label
        >学工号或姓名<span class="search-box"
          ><Search /><input v-model.trim="term" type="search" placeholder="查找师生" /></span
      ></label>
      <label
        >身份<select v-model="role">
          <option value="">全部身份</option>
          <option value="STUDENT">学生</option>
          <option value="TEACHER">教师</option>
        </select></label
      >
      <button @click="resetFilters"><RotateCcw />重置</button>
    </div>
    <div class="empty empty-stack" v-if="!matches.length">
      <UserRoundSearch />没有符合条件的师生
    </div>
    <div v-else class="scroll">
      <table>
        <thead>
          <tr>
            <th>学工号</th>
            <th>姓名</th>
            <th>身份</th>
            <th>账号状态</th>
            <th>预约权限</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="r in matches.slice((page - 1) * 12, page * 12)" :key="r.id">
            <td>{{ r.username }}</td>
            <td>
              <div class="row name-badge">
                <span
                  class="avatar"
                  :class="{ teacher: r.role === 'TEACHER' }"
                  aria-hidden="true"
                  >{{ r.name?.[0] }}</span>{{ r.name }}
              </div>
            </td>
            <td>{{ roles[r.role] }}</td>
            <td>
              <span :class="['tag', r.enabled ? 'ACTIVE' : 'CANCELLED']">{{
                r.enabled ? '启用' : '停用'
              }}</span>
            </td>
            <td>
              <span class="access" :class="{ 'read-only': !r.can_book }"
                ><component :is="r.can_book ? Check : Eye" />{{
                  r.can_book ? '可预约' : '仅浏览'
                }}</span
              >
            </td>
            <td>
              <button
                class="link"
                @click="edit = { ...r, enabled: !!r.enabled, can_book: !!r.can_book }"
              >
                编辑权限
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <div class="pager row end wrap">
      共 {{ matches.length }} 人&emsp;{{ page }} / {{ limit
      }}<button :disabled="page <= 1" @click="page--">上一页</button
      ><button :disabled="page >= limit" @click="page++">下一页</button>
    </div>
  </section>
  <Modal v-if="edit" :title="'编辑权限 · ' + edit.username" @close="!busy && (edit = undefined)">
    <form class="stack" @submit.prevent="save">
      <label>姓名<input v-model.trim="edit.name" required /></label>
      <label
        >身份<select v-model="edit.role">
          <option value="STUDENT">学生</option>
          <option value="TEACHER">教师</option>
        </select></label
      >
      <label class="check"><input v-model="edit.enabled" type="checkbox" />启用账号</label>
      <label class="check"><input v-model="edit.can_book" type="checkbox" />允许预约</label>
      <button :disabled="busy" class="primary">保存修改</button>
    </form>
  </Modal>
</template>
