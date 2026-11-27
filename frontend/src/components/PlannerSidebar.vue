<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'

import type { Category, Message } from '../api/types'
import { CATEGORY_ICON, CATEGORY_LABEL } from '../lib/format'
import { useWorkspace } from '../stores/workspace'

const emit = defineEmits<{ showCategory: [Category] }>()
const ws = useWorkspace()
const list = ref<HTMLElement | null>(null)
const text = ref('')

/** 대화로 쌓인 조건을 칩으로 보여준다. 수정·삭제는 대화로만 한다 (명세 D10). */
const groups = computed(() => {
  const c = ws.server?.constraints
  if (!c) return []
  const out: { label: string; items: string[] }[] = []
  const place: string[] = []
  if (c.meetingPlace) place.push(`약속 장소 · ${c.meetingPlace.name}`)
  if (c.origin) place.push(`출발 · ${c.origin.name}`)
  if (place.length) out.push({ label: '장소', items: place })
  const label = (k: string) => (k === 'COMMON' ? '' : `${CATEGORY_LABEL[k as Category]}: `)
  const prefs = Object.entries(c.preferences ?? {}).flatMap(([k, v]) => v.map((x) => label(k) + x))
  if (prefs.length) out.push({ label: '취향', items: prefs })
  const hard = Object.entries(c.hardConstraints ?? {}).flatMap(([k, v]) => v.map((x) => label(k) + x))
  if (hard.length) out.push({ label: '꼭 지킬 조건', items: hard })
  const excluded = Object.entries(c.excludedPlaces ?? {}).flatMap(([k, v]) => (v ?? []).map((x) => label(k) + x))
  if (excluded.length) out.push({ label: '제외한 곳', items: excluded })
  return out
})

/** 메시지에 딸린 후보를 카테고리별 개수로 요약 (카드는 가운데 영역에 있다) */
function cardSummary(m: Message): { cat: Category; n: number }[] {
  const all = ws.server?.candidates ?? {}
  const counts = new Map<Category, number>()
  for (const id of m.candidateIds) {
    const c = all[id]
    if (c && c.status !== 'REJECTED') counts.set(c.category, (counts.get(c.category) ?? 0) + 1)
  }
  return [...counts].map(([cat, n]) => ({ cat, n }))
}

watch(
  () => [ws.server?.messages.length, ws.server?.progress],
  async () => {
    await nextTick()
    list.value?.scrollTo({ top: list.value.scrollHeight, behavior: 'smooth' })
  },
  { immediate: true },
)

async function submit() {
  const value = text.value
  if (!value.trim() || ws.running || ws.sending) return
  text.value = ''
  await ws.send(value)
}

function onKey(e: KeyboardEvent) {
  // Enter 전송, Shift+Enter 줄바꿈, 한글 조합 중에는 전송하지 않음
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
    e.preventDefault()
    void submit()
  }
}
</script>

<template>
  <aside class="panel sidebar">
    <p class="panel-label">PLAN TOGETHER</p>
    <h2>함께 계획해요</h2>
    <p class="muted intro">조건 추가·수정·삭제는 대화로 말해 주세요.</p>

    <div v-if="groups.length" class="conditions">
      <div v-for="g in groups" :key="g.label" class="group">
        <p class="group-label">{{ g.label }}</p>
        <div class="chips">
          <span v-for="item in g.items" :key="item" class="chip">{{ item }}</span>
        </div>
      </div>
    </div>

    <div ref="list" class="messages" aria-live="polite">
      <p v-if="!ws.server?.messages.length" class="muted empty">
        예) "12월 5일 저녁 6시 강남역에서 친구 생일이야. 파스텔톤 케이크랑 꽃다발 찾아줘"
      </p>
      <article v-for="m in ws.server?.messages" :key="m.id" :class="['msg', m.role.toLowerCase()]">
        <small>{{ m.role === 'USER' ? '나' : '플래너' }}</small>
        <p>{{ m.text }}</p>
        <div v-if="m.role === 'ASSISTANT' && cardSummary(m).length" class="links">
          <button
            v-for="s in cardSummary(m)"
            :key="s.cat"
            class="see small-btn pill"
            @click="emit('showCategory', s.cat)"
          >
            {{ CATEGORY_ICON[s.cat] }} {{ CATEGORY_LABEL[s.cat] }} 후보 {{ s.n }}곳 보기
          </button>
        </div>
      </article>
      <p v-if="ws.running" class="progress" role="status">
        <span class="spinner sm" />{{ ws.server?.progress ?? '처리 중' }}
      </p>
    </div>

    <form class="composer" @submit.prevent="submit">
      <label for="composer-text" class="composer-label">대화로 조건 추가·수정</label>
      <textarea
        id="composer-text"
        v-model="text"
        rows="3"
        maxlength="2000"
        :placeholder="
          ws.running ? '찾는 중이에요. 끝나면 보낼 수 있어요.' : '예: 케이크는 초코 말고 딸기로. 2번 꽃집으로 할게.'
        "
        @keydown="onKey"
      />
      <p v-if="ws.error" class="error" role="alert">{{ ws.error }}</p>
      <button v-if="ws.running" type="button" class="send" @click="ws.cancel()">중지</button>
      <button v-else class="primary send" :disabled="!text.trim() || ws.sending">보내기</button>
    </form>
  </aside>
</template>

<style scoped>
.sidebar {
  display: flex;
  flex-direction: column;
  max-height: calc(100vh - 32px);
}

h2 {
  margin-bottom: 6px;
}

.intro {
  font-size: 0.85rem;
  margin-bottom: 14px;
}

.conditions {
  border-bottom: 1px solid var(--border);
  padding-bottom: 12px;
  margin-bottom: 12px;
  display: grid;
  gap: 10px;
}

.group-label {
  font-size: 0.8rem;
  font-weight: 600;
  margin: 0 0 6px;
}

.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.chips .chip {
  white-space: normal;
}

.messages {
  flex: 1;
  min-height: 160px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 2px;
}

.empty {
  font-size: 0.85rem;
  margin: auto 0;
}

.msg {
  background: var(--surface);
  border-radius: 12px;
  padding: 10px 14px;
  font-size: 0.9rem;
}

.msg.user {
  background: var(--soft);
  margin-left: 16px;
}

.msg small {
  display: block;
  font-size: 0.72rem;
  margin-bottom: 2px;
}

.msg p {
  margin: 0;
  white-space: pre-wrap;
  line-height: 1.6;
  overflow-wrap: anywhere;
}

.links {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}

.see {
  background: #fff;
  font-size: 0.8rem;
}

.progress {
  display: flex;
  gap: 8px;
  align-items: center;
  font-size: 0.85rem;
  color: var(--primary);
  margin: 0;
}

.composer {
  display: grid;
  gap: 8px;
  margin-top: 14px;
  border-top: 1px solid var(--border);
  padding-top: 14px;
}

.composer-label {
  font-size: 0.8rem;
  font-weight: 600;
}

textarea {
  border: 1px solid var(--border);
  border-radius: 12px;
  padding: 12px 14px;
  resize: vertical;
  font-size: 0.9rem;
  line-height: 1.6;
}

.send {
  width: 100%;
  padding: 14px;
}

.error {
  color: var(--danger);
  font-size: 0.85rem;
  margin: 0;
}
</style>
