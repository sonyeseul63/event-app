<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'

import CandidatesPanel from '../components/CandidatesPanel.vue'
import PlannerSidebar from '../components/PlannerSidebar.vue'
import TimelinePanel from '../components/TimelinePanel.vue'
import type { Category } from '../api/types'
import { CATEGORY_LABEL, dateTimeLabel } from '../lib/format'
import { rememberSession } from '../lib/lastSession'
import { useWorkspace } from '../stores/workspace'

const props = defineProps<{ id: string }>()
const ws = useWorkspace()
const loadError = ref<string | null>(null)

watch(
  () => props.id,
  async (id) => {
    loadError.value = null
    try {
      await ws.open(id)
      rememberSession(id)
    } catch {
      loadError.value = '계획을 불러오지 못했어요. 새로운 계획을 시작해 주세요.'
    }
  },
  { immediate: true },
)
onBeforeUnmount(() => ws.close())

const c = computed(() => ws.server?.constraints)

/** 상단 요약 칩: 대화로 쌓인 조건 (읽기 전용) */
const summary = computed(() => {
  const s = c.value
  if (!s) return []
  const out: string[] = []
  if (s.appointmentAt) out.push(`약속 ${dateTimeLabel(s.appointmentAt)}`)
  if (s.meetingPlace) out.push(s.meetingPlace.name)
  if (s.origin) out.push(`출발 ${s.origin.name}`)
  if (s.travelMode) out.push(s.travelMode === 'WALK' ? '도보' : '대중교통')
  return out
})

const stateLabel = computed(() => {
  if (ws.running) return '찾는 중'
  const status = ws.server?.activeRun?.status
  if (status === 'PARTIAL') return '일부 정보만 확인'
  if (status === 'FAILED') return '다시 시도 필요'
  const chosen = Object.keys(ws.chosen).length
  return chosen ? `${chosen}곳 선택함` : '대화 중'
})

/** 대화 속 "후보 n곳 보기"를 누르면 가운데 영역의 카테고리를 바꾼다 */
function showCategory(cat: Category) {
  ws.activeCategory = cat
}
</script>

<template>
  <main class="workspace">
    <p v-if="loadError" class="load-error">
      {{ loadError }} <RouterLink to="/">새로운 계획</RouterLink>
    </p>
    <template v-else-if="ws.server">
      <section class="title-row">
        <div>
          <p class="eyebrow">YOUR SPECIAL DAY</p>
          <h1>{{ c?.purpose ? `${c.purpose}, 함께 준비하고 있어요.` : '당신만의 하루가 만들어지고 있어요.' }}</h1>
          <div class="summary">
            <span v-for="s in summary" :key="s" class="chip">{{ s }}</span>
            <span v-for="cat in ws.categories" :key="cat" class="chip">{{ CATEGORY_LABEL[cat] }}</span>
            <strong class="state" :class="{ live: ws.running }">{{ stateLabel }}</strong>
          </div>
        </div>
      </section>

      <div class="grid">
        <PlannerSidebar class="col chat" @show-category="showCategory" />
        <CandidatesPanel class="col candidates" />
        <TimelinePanel class="col plan" />
      </div>
    </template>
    <div v-else class="loading"><span class="spinner" /></div>
  </main>
</template>

<style scoped>
.workspace {
  padding: 34px 3% 60px;
  max-width: 1560px;
  margin: 0 auto;
}

.title-row {
  margin-bottom: 30px;
}

.title-row h1 {
  font-size: 2rem;
  margin-bottom: 16px;
}

.summary {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.summary .chip {
  font-size: 0.85rem;
  padding: 9px 13px;
}

.state {
  font-size: 0.8rem;
  margin-left: 6px;
}

.state.live {
  color: var(--primary);
}

.grid {
  display: grid;
  grid-template-columns: minmax(270px, 300px) minmax(0, 1fr) minmax(290px, 320px);
  gap: 22px;
  align-items: start;
}

.col {
  min-width: 0;
}

.chat,
.plan {
  position: sticky;
  top: 16px;
}

.loading {
  display: grid;
  place-items: center;
  min-height: 50vh;
}

.load-error {
  color: var(--danger);
  text-align: center;
  padding: 60px 0;
}

@media (max-width: 1199px) {
  .grid {
    grid-template-columns: minmax(260px, 290px) minmax(0, 1fr);
  }

  .plan {
    grid-column: 1 / -1;
    position: static;
  }
}
</style>
