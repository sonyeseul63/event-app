<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'

import ChatPanel from '../components/ChatPanel.vue'
import SidePanel from '../components/SidePanel.vue'
import { useWorkspace } from '../stores/workspace'

const props = defineProps<{ id: string }>()
const ws = useWorkspace()
const loadError = ref<string | null>(null)
const tab = ref<'chat' | 'side'>('chat')

watch(
  () => props.id,
  async (id) => {
    loadError.value = null
    try {
      await ws.open(id)
    } catch {
      loadError.value = '세션을 불러오지 못했어요.'
    }
  },
  { immediate: true },
)
onBeforeUnmount(() => ws.close())
</script>

<template>
  <div class="workspace">
    <header>
      <RouterLink to="/" class="brand">기념일 준비 도우미</RouterLink>
      <span v-if="ws.server?.constraints.purpose" class="muted small purpose">{{ ws.server.constraints.purpose }}</span>
      <nav class="tabs">
        <button :class="{ active: tab === 'chat' }" @click="tab = 'chat'">대화</button>
        <button :class="{ active: tab === 'side' }" @click="tab = 'side'">일정·선택</button>
      </nav>
    </header>
    <p v-if="loadError" class="load-error">{{ loadError }}</p>
    <div v-else-if="ws.server" class="grid" :data-tab="tab">
      <ChatPanel class="chat" />
      <SidePanel class="side" />
    </div>
  </div>
</template>

<style scoped>
.workspace {
  height: 100dvh;
  display: flex;
  flex-direction: column;
}

header {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 20px;
  border-bottom: 1px solid var(--border);
  background: var(--surface);
}

.brand {
  font-weight: 700;
  color: var(--text);
  text-decoration: none;
  white-space: nowrap;
}

.purpose {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.tabs button {
  white-space: nowrap;
  padding: 4px 10px;
}

.tabs {
  margin-left: auto;
  display: none;
  gap: 4px;
}

.tabs button.active {
  background: var(--accent-soft);
  color: var(--accent);
  border-color: var(--accent-soft);
}

.grid {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: minmax(0, 1.6fr) minmax(320px, 1fr);
}

.chat,
.side {
  min-height: 0;
}

.side {
  border-left: 1px solid var(--border);
}

.load-error {
  padding: 20px;
  color: var(--danger);
}

@media (max-width: 900px) {
  header {
    padding: 8px 12px;
  }

  .tabs {
    display: flex;
    flex-shrink: 0;
  }

  .purpose {
    display: none;
  }

  .grid {
    grid-template-columns: 1fr;
  }

  .grid[data-tab='chat'] .side,
  .grid[data-tab='side'] .chat {
    display: none;
  }

  .side {
    border-left: none;
  }
}
</style>
