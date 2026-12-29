<script setup lang="ts">
import { computed } from 'vue'
import { catalog, times, finish } from './core'
import { invalid, type Need } from './allocation'
const props = defineProps<{ locked?: boolean }>()
const data = defineModel<Need>({ required: true })
const devices = computed(() =>
  catalog.value.devices.filter((d) => !data.value.lab_id || d.lab_id === data.value.lab_id),
)
const mismatch = computed(
  () =>
    data.value.lab_id &&
    data.value.course_id &&
    !catalog.value.courses
      .find((c) => c.id === data.value.course_id)
      ?.lab_ids.includes(data.value.lab_id),
)
function pickDevice() {
  if (data.value.device_id)
    data.value.lab_id =
      catalog.value.devices.find((d) => d.id === data.value.device_id)?.lab_id || 0
}
</script>
<template>
  <div class="need">
    <label
      >实验室<select
        v-model.number="data.lab_id"
        :disabled="props.locked"
        @change="data.device_id = 0"
      >
        <option :value="0">不限房间</option>
        <option v-for="r in catalog.labs" :key="r.id" :value="r.id">
          {{ r.code }} · {{ r.name }}
        </option>
      </select></label
    >
    <label
      >预约对象<select
        v-model.number="data.device_id"
        :disabled="props.locked"
        @change="pickDevice"
      >
        <option :value="0">整间实验室</option>
        <option v-for="d in devices" :key="d.id" :value="d.id">{{ d.code }} · {{ d.name }}</option>
      </select></label
    >
    <label
      >支持课程<select v-model.number="data.course_id">
        <option :value="0">不限课程</option>
        <option v-for="c in catalog.courses" :key="c.id" :value="c.id">
          {{ c.code }} · {{ c.name }}
        </option>
      </select></label
    >
    <label
      ><span class="clock-label"
        >最早开始 <small>{{ times[data.first - 1] }}</small></span
      ><select v-model.number="data.first">
        <option v-for="s in 10" :key="s" :value="s">第 {{ s }} 节</option>
      </select></label
    >
    <label
      ><span class="clock-label"
        >最晚结束 <small>{{ finish(data.last) }}</small></span
      ><select v-model.number="data.last">
        <option v-for="s in 10" :key="s" :value="s">第 {{ s }} 节</option>
      </select></label
    >
    <label
      >连续节数<select v-model.number="data.length">
        <option v-for="s in 10" :key="s" :value="s">{{ s }} 节</option>
      </select></label
    >
    <p v-if="invalid(data)" class="issue">
      所选区间容不下连续 {{ data.length }} 节，请调整起止节次或时长。
    </p>
    <p v-else-if="mismatch" class="issue">所选实验室不支持这门课程，请切换实验室或清除课程限制。</p>
  </div>
</template>
<style scoped>
.need {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 13px;
}
.clock-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 2px;
  flex-wrap: wrap;
}
.clock-label small {
  font-size: 12px;
  color: var(--accent);
  font-weight: 500;
}
.need {
  align-items: end;
}
.need label {
  font-size: 13px;
}
@media (max-width: 460px) {
  .clock-label {
    font-size: 12px;
  }
  .clock-label small {
    font-size: 11px;
  }
}
@media (min-width: 366px) and (max-width: 395px) {
  .clock-label {
    flex-direction: column;
    align-items: flex-start;
  }
}
select {
  width: 100%;
  max-width: 100%;
  text-overflow: ellipsis;
}
.issue {
  grid-column: 1/-1;
  color: var(--red);
  margin: 0;
  font-size: 13px;
}
@media (max-width: 700px),
  (min-width: 1101px) and (max-width: 1600px),
  (min-width: 900px) and (max-width: 1080px) {
  .need {
    grid-template-columns: repeat(6, minmax(0, 1fr));
    gap: 11px;
  }
  .need label {
    grid-column: span 2;
  }
  .need label:nth-child(-n + 2) {
    grid-column: span 3;
  }
  .need label:nth-child(3) {
    grid-column: 1/-1;
  }
  .need select {
    padding-inline: 7px;
  }
}
@media (max-width: 460px) {
  .need label:nth-child(-n + 2) {
    grid-column: 1/-1;
  }
  .need select {
    padding-inline: 5px;
  }
}
@media (max-width: 365px) {
  .need {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .need label:nth-child(4),
  .need label:nth-child(5) {
    grid-column: span 1;
  }
}
</style>
