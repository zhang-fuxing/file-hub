<script setup>
defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 18 }
})

const paths = {
  folder: [
    'M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z'
  ],
  file: [
    'M6 3h8l4 4v14H6z',
    'M14 3v4h4'
  ],
  image: [
    'M4 5h16v14H4z',
    'M4 16l4.5-4.5 3.5 3.5 3-3L20 16',
    'M8.5 9h.01'
  ],
  video: [
    'M4 6.5h11v11H4z',
    'M15 10.5l5-3v9l-5-3'
  ],
  download: [
    'M12 3v12',
    'M7 10l5 5 5-5',
    'M5 20h14'
  ],
  upload: [
    'M12 16V4',
    'M7 9l5-5 5 5',
    'M5 20h14'
  ],
  trash: [
    'M4 7h16',
    'M10 11v6M14 11v6',
    'M6 7l1 13h10l1-13',
    'M9 7V4h6v3'
  ],
  plus: [
    'M12 5v14M5 12h14'
  ],
  folderPlus: [
    'M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z',
    'M12 11v6M9 14h6'
  ],
  refresh: [
    'M4 12a8 8 0 0 1 14-5l2 2',
    'M20 4v5h-5',
    'M20 12a8 8 0 0 1-14 5l-2-2',
    'M4 20v-5h5'
  ],
  close: [
    'M6 6l12 12M18 6L6 18'
  ],
  chevronRight: [
    'M9 6l6 6-6 6'
  ],
  chevronLeft: [
    'M15 6l-6 6 6 6'
  ],
  check: [
    'M5 13l4 4L19 7'
  ],
  pause: [
    'M9 5v14M15 5v14'
  ],
  play: [
    'M8 5l11 7-11 7z'
  ],
  alert: [
    'M12 4l9 16H3z',
    'M12 10v5M12 18h.01'
  ],
  server: [
    'M4 4h16v7H4zM4 13h16v7H4z',
    'M8 7.5h.01M8 16.5h.01'
  ],
  menu: [
    'M4 7h16M4 12h16M4 17h16'
  ],
  search: [
    'M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14z',
    'M20 20l-4.2-4.2'
  ],
  arrowUp: [
    'M12 19V5',
    'M6 11l6-6 6 6'
  ],
  arrowDown: [
    'M12 5v14',
    'M6 13l6 6 6-6'
  ],
  list: [
    'M8 6h12M8 12h12M8 18h12',
    'M4 6h.01M4 12h.01M4 18h.01'
  ],
  grid: [
    'M4 4h6v6H4z',
    'M14 4h6v6h-6z',
    'M4 14h6v6H4z',
    'M14 14h6v6h-6z'
  ],
  key: [
    'M15.5 8.5a5.5 5.5 0 1 0-7.78 7.78 5.5 5.5 0 0 0 7.78-7.78z',
    'M15.5 8.5L20 4',
    'M17.5 6.5l2 2',
    'M19.5 4.5l2 2'
  ]
}
</script>

<template>
  <svg
    class="app-icon"
    :width="size"
    :height="size"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    stroke-width="1.8"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
  >
    <path v-for="(d, index) in (paths[name] || [])" :key="index" :d="d" />
  </svg>
</template>