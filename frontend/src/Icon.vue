<script setup lang="ts">
const paths = {
  logo: "M2 11L22 2 14 22 10 14 2 11ZM10 14L22 2M4 17L2 19M7 20L5 22",
  star: "M12 2l3 6.4 7 .9-5.1 5 1.3 7L12 18l-6.2 3.3 1.3-7L2 9.3l7-.9Z",
  comment: "M4 3h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H9l-6 4v-4a2 2 0 0 1-1-2V5a2 2 0 0 1 2-2Z",
  heart: "M12 21L3 12C-3 4 7 0 12 7C17 0 27 4 21 12Z",
  plus: "M12 4V20M4 12H20",
  search: "M17 10A7 7 0 1 1 3 10A7 7 0 1 1 17 10M15 15L21 21",
  arrow: "M3 12H21M14 5L21 12 14 19",
  down: "M12 2V16M6 10L12 16 18 10M3 16V21H21V16",
};
defineProps<{ name: keyof typeof paths }>();
</script>
<template>
  <svg
    aria-hidden="true"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    stroke-width="1.9"
    stroke-linecap="round"
    stroke-linejoin="round"
  >
    <path :d="paths[name]" />
  </svg>
</template>
