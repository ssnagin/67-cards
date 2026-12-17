<script setup lang="ts">
// Ретро-логотип: терракотовая плитка с «67» и словом CARDS.
withDefaults(defineProps<{ to?: string }>(), { to: '/cards' })
</script>

<template>
  <NuxtLink
    :to="to"
    class="group inline-flex shrink-0 items-center gap-3 rounded-control text-content focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-focus"
    aria-label="67 Cards — на главную"
  >
    <span
      class="grid h-[46px] w-[46px] -rotate-3 place-items-center rounded-[14px] border-2 border-navy-700/20 bg-brand-primary font-display text-[19px] leading-none text-white shadow-retro-sm transition-transform duration-200 group-hover:rotate-0 group-hover:-translate-y-0.5 group-hover:shadow-retro sm:h-[52px] sm:w-[52px] sm:text-[21px]"
    >67</span>
    <span class="flex flex-col leading-none">
      <span class="font-display text-[17px] tracking-[0.08em] text-navy-700 sm:text-[19px]">CARDS</span>
      <span class="mt-1 hidden text-[10px] font-bold uppercase tracking-[0.22em] text-teal-600 sm:block">квизы и игры</span>
    </span>
  </NuxtLink>
</template>
