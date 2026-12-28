<script setup lang="ts">
import { reactive, ref } from 'vue'
import { FlaskConical, ArrowRight, Eye, EyeOff } from '@lucide/vue'
import { api, go, report } from './core'
const emit = defineEmits<{ login: [] }>()
const register = ref(false),
  reveal = ref(false),
  busy = ref(false)
const form = reactive({ username: '', password: '', name: '', role: 'STUDENT' })
const demos = [
  ['学生', 'S001'],
  ['教师', 'T001'],
  ['管理员', 'admin'],
]
async function submit() {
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
  form.username = id
  form.password = 'Demo@12345'
}
</script>
<template>
  <div class="entry">
    <section class="welcome">
      <div class="brand">
        <span class="mark"><FlaskConical /></span> 实验室智能预约平台
      </div>
      <div class="slogan">
        <small>LAB RESERVATION&emsp; /&emsp;预约工作台</small>
        <h1>让每一次实验，<br />都有合适的空间。</h1>
        <p>探索实验室与设备，按教学节次安排实验。</p>
      </div>
      <svg class="lab-art" aria-hidden="true" viewBox="0 0 540 305" fill="none">
        <g transform="translate(270 154) scale(1 .53) rotate(45)">
          <path d="M-175 -175H175V175H-175Z" fill="#154846" stroke="#72c7b4" />
          <path
            v-for="n in 13"
            :key="n"
            :d="'M' + (-175 + n * 25) + ' -175v350M-175 ' + (-175 + n * 25) + 'h350'"
            stroke="#406a66"
          />
          <path
            v-for="i in [0, 1, 2, 3, 4]"
            :key="'s' + i"
            :d="'M' + (-128 + i * 50) + ' -120 h45 v94 h-45z'"
            :fill="i === 3 ? '#b9ec94' : '#40867c'"
            stroke="#9bd3be"
          />
          <path
            v-for="i in [0, 1, 2, 3, 4]"
            :key="'t' + i"
            :d="'M' + (-128 + i * 50) + ' 30 h45 v94 h-45z'"
            :fill="i === 1 ? '#a3decd' : '#2c6e68'"
            stroke="#7fbeb4"
          />
        </g>
        <path d="M350 141V32H222" stroke="#cfed97" stroke-dasharray="3 4" />
        <circle cx="350" cy="141" r="5" fill="#dffdb7" />
        <rect x="143" y="16" width="110" height="32" rx="6" fill="#d7f6b9" />
        <text x="166" y="37" font-size="14" font-weight="700" fill="#1e5146">A301 · 可约</text>
      </svg>
    </section>
    <section class="login">
      <form class="stack" @submit.prevent="submit">
        <div>
          <h1>{{ register ? '师生实名注册' : '欢迎登录' }}</h1>
          <p>{{ register ? '身份信息须与模拟名册一致' : '请使用学工号或管理员账号登录' }}</p>
        </div>
        <div v-if="register" class="row equal">
          <label
            >姓名<input v-model.trim="form.name" required maxlength="40" autocomplete="name"
          /></label>
          <label
            >身份<select v-model="form.role">
              <option value="STUDENT">学生</option>
              <option value="TEACHER">教师</option>
            </select></label
          >
        </div>
        <label
          >{{ register ? '学工号' : '账号'
          }}<input
            v-model.trim="form.username"
            required
            autocomplete="username"
            placeholder="请输入账号"
            maxlength="64"
        /></label>
        <label
          >密码
          <div class="secret">
            <input
              v-model="form.password"
              :type="reveal ? 'text' : 'password'"
              required
              :autocomplete="register ? 'new-password' : 'current-password'"
              :minlength="register ? 8 : 1"
              :maxlength="register ? 64 : 128"
              :placeholder="register ? '8 至 64 位，不超过 72 字节' : '请输入密码'"
            /><button
              type="button"
              class="icon"
              :aria-label="reveal ? '隐藏密码' : '显示密码'"
              @click="reveal = !reveal"
            >
              <component :is="reveal ? EyeOff : Eye" />
            </button></div
        ></label>
        <button class="primary big" :disabled="busy">
          {{ register ? '注册并登录' : '登录' }}<ArrowRight />
        </button>
        <button type="button" class="link" @click="change(!register)">
          {{ register ? '已有账号，返回登录' : '还没有账号？师生实名注册' }}
        </button>
        <section v-if="!register" class="demo">
          <small>本地演示 · 选择身份填入示例账号</small>
          <div class="row equal">
            <button v-for="[role, id] in demos" :key="id" type="button" @click="fillDemo(id)">
              {{ role }}
            </button>
          </div>
        </section>
      </form>
    </section>
  </div>
</template>
