<script setup lang="ts">
import { computed, ref } from "vue";
import { useWorkshop } from "./store";
import Landscape from "./Landscape.vue";
import Icon from "./Icon.vue";
const s = useWorkshop(),
  query = ref("");
const list = computed(() =>
  s.games.filter((g) =>
    g.name.toLowerCase().includes(query.value.trim().toLowerCase()),
  ),
);
</script>
<template>
  <div id="tools">
    <h2>游戏广场</h2>
    <label
      ><Icon name="search" /><input
        v-model="query"
        type="search"
        aria-label="搜索游戏"
        placeholder="搜索游戏名称"
    /></label>
  </div>
  <p class="muted">
    共 {{ list.length }} 款游戏 · 进入专区探索支线剧情与后日谈
  </p>
  <div id="grid">
    <RouterLink
      v-for="g in list"
      :key="g.id"
      class="card game"
      :to="'/games/' + g.id"
      ><Landscape :id="g.id" />
      <div>
        <h3>{{ g.name }}</h3>
        {{ g.count }} 部作品 <Icon name="arrow" /></div
    ></RouterLink>
  </div>
  <p v-if="!list.length" class="empty">没有找到匹配的游戏。</p>
</template>
