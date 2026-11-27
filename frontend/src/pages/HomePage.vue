<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'

import { api, ApiRequestError } from '../api/client'
import type { Category } from '../api/types'
import { CATEGORY_ICON, CATEGORY_LABEL } from '../lib/format'
import { rememberSession } from '../lib/lastSession'

const router = useRouter()
const ORDER: Category[] = ['CAKE', 'FLOWER', 'RESTAURANT']
const picked = ref<Set<Category>>(new Set(['CAKE', 'FLOWER', 'RESTAURANT']))
const text = ref('')
const starting = ref(false)
const error = ref<string | null>(null)

const canStart = computed(() => picked.value.size > 0 && text.value.trim().length > 0 && !starting.value)

function toggle(c: Category) {
  const next = new Set(picked.value)
  if (next.has(c)) next.delete(c)
  else next.add(c)
  picked.value = next
}

/** 조건은 대화로만 받는다. 고른 카테고리는 첫 메시지에 함께 담아 보낸다. */
async function start() {
  if (!canStart.value) return
  starting.value = true
  error.value = null
  try {
    const { sessionId } = await api.createSession()
    rememberSession(sessionId)
    const items = ORDER.filter((c) => picked.value.has(c))
      .map((c) => CATEGORY_LABEL[c])
      .join(', ')
    await api.sendMessage(sessionId, `${text.value.trim()}\n준비할 것: ${items}`, crypto.randomUUID())
    await router.push(`/sessions/${sessionId}`)
  } catch (e) {
    error.value = e instanceof ApiRequestError ? e.message : '서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.'
    starting.value = false
  }
}
</script>

<template>
  <main class="page home">
    <section class="hero">
      <div>
        <p class="eyebrow">A LITTLE PLAN. A SPECIAL DAY.</p>
        <h1>특별한 하루를<br />함께 준비해요.</h1>
        <p>
          마음을 전할 케이크부터 기분 좋은 저녁까지.<br />당신의 취향과 일정에 맞는 하루를 함께 찾아요.
        </p>
      </div>
      <div class="hero-illustration" aria-hidden="true">
        <span class="large">🎂</span>
        <span class="float a">🌷 마음을 담은 꽃 한 다발</span>
        <span class="float b">나만의 하루, 차근차근.</span>
        <span class="spark">✳</span>
        <span class="caption">MAKE ROOM FOR JOY</span>
      </div>
    </section>

    <form @submit.prevent="start">
      <h2>어떤 하루를 준비할까요?</h2>
      <p class="muted small-p">필요한 것만 선택하세요.</p>
      <div class="category-grid">
        <button
          v-for="c in ORDER"
          :key="c"
          type="button"
          :class="['category-option', { selected: picked.has(c) }]"
          :aria-pressed="picked.has(c)"
          @click="toggle(c)"
        >
          <span class="symbol">{{ CATEGORY_ICON[c] }}</span>
          <strong>{{ CATEGORY_LABEL[c] }}</strong>
          <span class="check">{{ picked.has(c) ? '✓' : '' }}</span>
        </button>
      </div>

      <label class="ask">
        <span>약속 날짜·시간, 장소, 취향을 편하게 적어 주세요</span>
        <textarea
          v-model="text"
          rows="3"
          maxlength="1500"
          placeholder="예: 12월 5일 토요일 저녁 6시에 강남역에서 친구 생일 모임이 있어. 신촌역에서 출발하고, 파스텔톤으로 준비하고 싶어."
        />
      </label>

      <div class="start-row">
        <p class="muted">장소만 알려 주셔도 후보를 볼 수 있어요. 나머지는 대화로 더 알려 주세요.</p>
        <button class="primary pill start" :disabled="!canStart">
          {{ starting ? '준비하고 있어요…' : 'AI와 계획 시작하기' }}
        </button>
      </div>
      <p v-if="error" class="error">{{ error }}</p>
    </form>
    <p class="footnote muted">선택은 가볍게, 확인은 꼼꼼하게. 실제 주문·예약은 직접 진행해 주세요.</p>
  </main>
</template>

<style scoped>
.page {
  max-width: 1100px;
  margin: auto;
  padding: 50px 30px;
}

.hero {
  display: grid;
  grid-template-columns: 1.2fr 1fr;
  gap: 30px;
  align-items: center;
  min-height: 310px;
  margin-bottom: 40px;
}

.hero h1 {
  font-size: 3.5rem;
  font-weight: 700;
  margin-bottom: 22px;
}

.hero p {
  color: var(--muted);
  max-width: 490px;
}

.hero-illustration {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--soft);
  border-radius: 100%;
  width: 360px;
  height: 280px;
  justify-self: center;
}

.hero-illustration .large {
  font-size: 7rem;
  filter: drop-shadow(5px 12px 10px #98344912);
  transform: rotate(-12deg);
}

.float {
  position: absolute;
  background: #fff;
  border: 1px solid var(--border);
  border-radius: 12px;
  padding: 10px 16px;
  font-size: 0.85rem;
  box-shadow: 0 6px 18px #0000000d;
}

.float.a {
  top: 10px;
  left: -10px;
  transform: rotate(-6deg);
}

.float.b {
  bottom: 20px;
  right: -30px;
  transform: rotate(5deg);
}

.spark {
  position: absolute;
  top: 30px;
  right: 30px;
  color: var(--primary);
  font-size: 2.4rem;
}

.caption {
  position: absolute;
  bottom: 30px;
  left: 30px;
  font-size: 0.75rem;
  letter-spacing: 0.2em;
  color: var(--primary);
  transform: rotate(-8deg);
}

.small-p {
  font-size: 0.9rem;
}

.category-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 14px;
  margin-bottom: 28px;
}

.category-option {
  border: 1px solid var(--border);
  border-radius: var(--radius);
  padding: 20px;
  min-height: 142px;
  text-align: left;
  position: relative;
  display: flex;
  flex-direction: column;
  justify-content: flex-end;
  font-size: 1.05rem;
}

.category-option.selected {
  border: 1.5px solid var(--primary);
  background: var(--soft);
}

.category-option .symbol {
  font-size: 2rem;
  display: block;
  margin: 0 0 12px;
}

.category-option .check {
  position: absolute;
  right: 15px;
  top: 18px;
  border-radius: 50%;
  width: 22px;
  height: 22px;
  display: grid;
  place-items: center;
  border: 1px solid var(--border);
  font-size: 0.75rem;
}

.category-option.selected .check {
  background: var(--primary);
  border-color: var(--primary);
  color: #fff;
}

.ask {
  display: grid;
  gap: 10px;
  font-weight: 600;
}

textarea {
  border: 1px solid var(--border);
  border-radius: var(--radius);
  padding: 18px 20px;
  resize: vertical;
  line-height: 1.7;
  font-weight: 400;
}

.start-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  border-top: 1px solid var(--border);
  margin-top: 28px;
  padding-top: 24px;
}

.start-row p {
  margin: 0;
  font-size: 0.9rem;
}

.start {
  padding: 16px 32px;
  font-size: 1rem;
  white-space: nowrap;
}

.error {
  color: var(--danger);
}

.footnote {
  text-align: center;
  font-size: 0.8rem;
  margin-top: 36px;
}

@media (max-width: 1199px) {
  .hero h1 {
    font-size: 2.8rem;
  }

  .hero-illustration {
    width: 290px;
    height: 250px;
  }
}

@media (max-width: 767px) {
  .page {
    padding: 30px 20px;
  }

  .hero {
    grid-template-columns: 1fr;
    gap: 5px;
    min-height: 0;
  }

  .hero h1 {
    font-size: 2.5rem;
    margin-bottom: 15px;
  }

  .hero-illustration {
    display: none;
  }

  .category-grid {
    grid-template-columns: repeat(3, 1fr);
    gap: 10px;
  }

  .category-option {
    min-height: 115px;
    padding: 16px;
  }

  .start-row {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
