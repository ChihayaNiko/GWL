<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from "vue";
import { paint } from "./art";
const props = defineProps<{ id: number }>();
const el = ref<HTMLCanvasElement>();
function draw() {
  if (el.value?.clientWidth) paint(el.value, props.id);
}
const observer = new ResizeObserver(draw);
onMounted(() => observer.observe(el.value!));
onUnmounted(() => observer.disconnect());
watch(() => props.id, draw);
</script>
<template><canvas ref="el" aria-hidden="true" /></template>
