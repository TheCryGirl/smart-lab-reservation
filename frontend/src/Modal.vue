<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { notice } from './core'
import { X } from '@lucide/vue'
defineProps<{ title: string; wide?: boolean }>()
const emit = defineEmits<{ close: [] }>()
const dialog = ref<HTMLDialogElement>()
onMounted(() => {
  notice.value = undefined
  dialog.value?.showModal()
})
</script>
<template>
  <dialog ref="dialog" :class="{ wide }" :aria-label="title" @cancel.prevent="emit('close')">
    <div class="row spread modal-title">
      <h2>{{ title }}</h2>
      <button class="icon" aria-label="关闭" @click="emit('close')"><X /></button>
    </div>
    <slot />
    <div v-if="notice?.error" role="alert" class="warning">{{ notice.text }}</div>
  </dialog>
</template>
