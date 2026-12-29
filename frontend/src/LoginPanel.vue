<script setup lang="ts">
import { reactive, ref } from 'vue'
import {
  ArrowRight,
  Eye,
  EyeOff,
  UserRound,
  LockKeyhole,
  GraduationCap,
  Presentation,
  ShieldCheck,
  LoaderCircle,
} from '@lucide/vue'
import { api, go, report } from './core'
import LabScene from './LabScene.vue'
const emit = defineEmits<{ login: [] }>()
const register = ref(false),
  reveal = ref(false),
  busy = ref(false)
const form = reactive({ username: '', password: '', name: '', role: 'STUDENT' })
const demos = [
  { role: '学生', id: 'S001', icon: GraduationCap },
  { role: '教师', id: 'T001', icon: Presentation },
  { role: '管理员', id: 'admin', icon: ShieldCheck },
]
async function submit() {
  if (busy.value) return
  busy.value = true
  try {
    await api(
      register.value ? '/auth/register' : '/auth/login',
      register.value ? form : { username: form.username, password: form.password },
    )
    go('')
    emit('login')
  } catch (e) {
    report(e)
  } finally {
    busy.value = false
  }
}
function change(mode: boolean) {
  register.value = mode
  reveal.value = false
  form.username = ''
  form.password = ''
  form.name = ''
}
function fillDemo(id: string) {
  reveal.value = false
  form.username = id
  form.password = 'Demo@12345'
}
</script>
<template>
  <main class="auth-view">
    <div class="auth-brand">
      <img src="/lab.svg" alt="" width="42" height="42" />智能实验室<span>河北工业大学</span>
    </div>
    <div class="auth-body">
      <section class="auth-intro">
        <div class="auth-copy">
          <h1>实验室智能<span>预约平台</span></h1>
          <p>查找实验室与设备，按教学节次安排实验。</p>
        </div>
        <div class="auth-art"><LabScene /></div>
      </section>
      <section class="auth-card" aria-labelledby="entry-title">
        <form @submit.prevent="submit">
          <h2 id="entry-title">{{ register ? '师生实名注册' : '欢迎登录' }}</h2>
          <p>
            {{ register ? '请填写与校内模拟名册一致的身份信息' : '请使用学工号或管理员账号登录' }}
          </p>
          <fieldset :disabled="busy" class="stack">
            <div v-if="register" class="row equal">
              <label
                >姓名<input
                  v-model.trim="form.name"
                  required
                  maxlength="40"
                  autocomplete="name"
                  placeholder="真实姓名"
              /></label>
              <label
                >身份<select v-model="form.role">
                  <option value="STUDENT">学生</option>
                  <option value="TEACHER">教师</option>
                </select></label
              >
            </div>
            <label
              >{{ register ? '学工号' : '账号' }}
              <span class="auth-field"
                ><UserRound /><input
                  v-model.trim="form.username"
                  required
                  autocomplete="username"
                  :placeholder="register ? '请输入学工号' : '请输入学工号或管理员账号'"
                  maxlength="64"
              /></span>
            </label>
            <div class="password-area">
              <label for="account-pass">密码</label>
              <div class="auth-field">
                <LockKeyhole />
                <input
                  id="account-pass"
                  v-model="form.password"
                  :type="reveal ? 'text' : 'password'"
                  required
                  :autocomplete="register ? 'new-password' : 'current-password'"
                  :minlength="register ? 8 : 1"
                  :maxlength="register ? 64 : 128"
                  :placeholder="register ? '8 至 64 位，不超过 72 字节' : '请输入密码'"
                />
                <button
                  type="button"
                  class="icon"
                  :aria-label="reveal ? '隐藏密码' : '显示密码'"
                  @click="reveal = !reveal"
                >
                  <component :is="reveal ? EyeOff : Eye" />
                </button>
              </div>
            </div>
            <button class="primary big auth-submit" :aria-busy="busy">
              <LoaderCircle v-if="busy" class="spin" />{{
                busy ? '正在处理…' : register ? '注册并登录' : '登录'
              }}<ArrowRight v-if="!busy" />
            </button>
          </fieldset>
          <div class="auth-switch">
            <span>{{ register ? '已有账号？' : '还没有账号？' }}</span><button
              class="link"
              type="button"
              :disabled="busy"
              @click="change(!register)"
            >
              {{ register ? '返回登录' : '师生实名注册' }}
            </button>
          </div>
          <section v-if="!register" class="demo-roles">
            <div>选择演示身份</div>
            <div class="row equal">
              <button
                v-for="item in demos"
                :key="item.id"
                type="button"
                :disabled="busy"
                :class="{ active: form.username === item.id }"
                :aria-label="item.role"
                :title="'填入' + item.role + '演示账号'"
                @click="fillDemo(item.id)"
              >
                <component :is="item.icon" />{{ item.role }}
              </button>
            </div>
          </section>
        </form>
      </section>
    </div>
  </main>
</template>
<style scoped src="./login.css"></style>
