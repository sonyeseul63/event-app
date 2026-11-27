<script setup lang="ts">
import { computed, watch } from 'vue'

import type { Candidate, Category } from '../api/types'
import { CATEGORY_ICON, CATEGORY_LABEL, fitRank } from '../lib/format'
import { useWorkspace } from '../stores/workspace'
import CandidateCard from './CandidateCard.vue'

const ws = useWorkspace()

const TITLE: Record<Category, string> = {
  FLOWER: '꽃다발, 마음에 드는 곳으로',
  CAKE: '케이크, 마음에 드는 곳으로',
  RESTAURANT: '식당, 기분 좋은 자리로',
}

// 처음 열었을 때나 보던 카테고리가 사라지면 첫 카테고리를 보여준다
watch(
  () => ws.categories,
  (cats) => {
    if (!ws.activeCategory || !cats.includes(ws.activeCategory)) ws.activeCategory = cats[0] ?? null
  },
  { immediate: true },
)

/** 결정 → 선택 → 재확인 → 추천 순, 같은 상태면 최신 조사 → 취향 일치 단계 → 번호 순 */
const RANK: Record<string, number> = { CONFIRMED: 0, SELECTED: 1, NEEDS_REVIEW: 2, SUGGESTED: 3 }
const list = computed<Candidate[]>(() =>
  ws.candidates
    .filter((c) => c.category === ws.activeCategory && c.status !== 'REJECTED')
    .sort(
      (a, b) =>
        RANK[a.status] - RANK[b.status] ||
        b.evaluatedConstraintVersion - a.evaluatedConstraintVersion ||
        fitRank(a.preferenceFit) - fitRank(b.preferenceFit) ||
        a.displayNo - b.displayNo,
    ),
)

const countOf = (cat: Category) =>
  ws.candidates.filter((c) => c.category === cat && c.status !== 'REJECTED').length

/** 카드가 만들어진 뒤 조건이 바뀌었으면 "이전 조건 기준"으로 흐리게 표시한다 (§6.3) */
function stale(c: Candidate): boolean {
  return c.status === 'SUGGESTED' && c.evaluatedConstraintVersion < (ws.server?.constraints.version ?? 0)
}
</script>

<template>
  <section class="candidates-panel">
    <div v-if="ws.categories.length" class="tabs" role="tablist" aria-label="준비 항목">
      <button
        v-for="cat in ws.categories"
        :key="cat"
        role="tab"
        :aria-selected="ws.activeCategory === cat"
        :class="['tab', 'pill', { active: ws.activeCategory === cat }]"
        @click="ws.activeCategory = cat"
      >
        {{ CATEGORY_ICON[cat] }} {{ CATEGORY_LABEL[cat] }}
        <span v-if="ws.chosen[cat]" class="tick" aria-label="선택함">✓</span>
        <span v-else-if="countOf(cat)" class="count">{{ countOf(cat) }}</span>
      </button>
    </div>

    <template v-if="ws.activeCategory">
      <header class="head">
        <div>
          <h2>{{ TITLE[ws.activeCategory] }}</h2>
          <p class="muted sub">추천 이유마다 근거 링크가 붙어 있어요 · 카테고리당 최대 3곳씩 추천</p>
        </div>
        <span class="muted small">{{ list.length }}개 후보</span>
      </header>
      <p class="notice-box">
        사진·리뷰는 AI가 확인하고 <strong>판단 결과와 출처</strong>만 보여드려요. 영업시간·예약 가능 여부는 링크에서
        한 번 더 확인해 주세요.
      </p>

      <div v-if="ws.undo" class="undo" role="status">
        <span>{{ ws.undo.label }}</span>
        <button class="small-btn pill" @click="ws.revertSelection()">되돌리기</button>
      </div>

      <p v-if="ws.running" class="progress" role="status">
        <span class="spinner sm" /> {{ ws.server?.progress ?? '후보를 찾는 중' }}
      </p>

      <div v-if="list.length" class="cards">
        <CandidateCard v-for="c in list" :key="c.id" :candidate="c" :stale="stale(c)" />
      </div>
      <div v-else-if="!ws.running" class="empty">
        <span class="big">{{ CATEGORY_ICON[ws.activeCategory] }}</span>
        <p>아직 {{ CATEGORY_LABEL[ws.activeCategory] }} 후보가 없어요.</p>
        <p class="muted small">왼쪽 대화에서 약속 장소와 취향을 알려 주면 찾아드려요.</p>
      </div>
    </template>

    <div v-else class="empty first">
      <span v-if="ws.running" class="spinner" />
      <span v-else class="big">🎁</span>
      <p>{{ ws.running ? (ws.server?.progress ?? '요청을 정리하고 있어요') : '무엇을 준비할지 알려 주세요.' }}</p>
      <p class="muted small">꽃다발 · 케이크 · 식당 중 필요한 것을 대화로 말하면 후보가 여기에 나타나요.</p>
    </div>
  </section>
</template>

<style scoped>
.tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 22px;
}

.tab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 11px 18px;
}

.tab.active {
  background: var(--text);
  border-color: var(--text);
  color: #fff;
}

.tab.active:hover {
  background: #000;
}

.count,
.tick {
  font-size: 0.72rem;
  min-width: 20px;
  height: 20px;
  border-radius: 99px;
  display: inline-grid;
  place-items: center;
  background: var(--surface);
  color: var(--muted);
  padding: 0 5px;
}

.tick {
  background: var(--primary);
  color: #fff;
}

.head {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 12px;
}

.head h2 {
  font-size: 1.55rem;
  margin-bottom: 4px;
}

.sub {
  font-size: 0.85rem;
  margin: 0;
}

.undo {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  border: 1px solid var(--border);
  border-radius: 12px;
  padding: 10px 14px;
  font-size: 0.85rem;
  margin-bottom: 14px;
}

.progress {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 0.9rem;
  color: var(--primary);
}

.cards {
  display: grid;
  gap: 18px;
}

.empty {
  border: 1px dashed var(--border);
  border-radius: var(--radius);
  padding: 44px 20px;
  display: grid;
  justify-items: center;
  text-align: center;
  gap: 4px;
}

.empty p {
  margin: 0;
}

.empty.first {
  min-height: 320px;
  align-content: center;
}

.big {
  font-size: 2.6rem;
  margin-bottom: 8px;
}
</style>
