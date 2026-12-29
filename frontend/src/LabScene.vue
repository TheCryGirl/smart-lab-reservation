<script setup lang="ts">
import { useId } from 'vue'
const props = defineProps<{ unit?: 'pc' | 'scope' | 'arm' | 'lab' }>()
const id = useId()
const paint = (key: string) => 'url(#' + id + '-' + key + ')'
const colors: Record<string, string[]> = {
  surface: ['#ffffff', '#edf3ff', '#bccffc'],
  edge: ['#a6b8ff', '#6884fa', '#5364da'],
  side: ['#768dfc', '#4657d9', '#283da7'],
  metal: ['#e6edff', '#b1c5f7', '#7894df'],
  glass: ['#edf6ff', '#c6dafe', '#a4bcff'],
  screen: ['#435dec', '#2439a6', '#161e69'],
  blue: ['#8ea8ff', '#5369fa', '#3348d2'],
  joint: ['#5466d9', '#3445ae', '#202c88'],
  aqua: ['#90fff3', '#28cec7', '#0c92af'],
  light: ['#ffffff', '#f6fbff', '#d8e5fe'],
}
</script>
<template>
  <svg
    class="lab-scene"
    :viewBox="
      !props.unit || props.unit === 'lab'
        ? '0 0 700 475'
        : props.unit === 'pc'
          ? '45 23 338 285'
          : props.unit === 'arm'
            ? '292 28 352 278'
            : '167 190 328 223'
    "
    fill="none"
    aria-hidden="true"
    focusable="false"
  >
    <defs>
      <linearGradient
        v-for="(set, n) in colors"
        :id="id + '-' + n"
        :key="n"
        x1="0%"
        y1="0%"
        x2="85%"
        y2="100%"
      >
        <stop v-for="(c, i) of set" :key="c" :offset="i / 2" :stop-color="c" />
      </linearGradient>
      <filter
        :id="id + '-shadow'"
        x="-40%"
        y="-50%"
        width="190%"
        height="240%"
        color-interpolation-filters="sRGB"
      >
        <feGaussianBlur stdDeviation="12" />
      </filter>
    </defs>
    <g v-if="!unit || unit === 'lab'" stroke-linejoin="round">
      <path
        d="M44 289 345 137 662 286 352 450Z"
        fill="#5471ce"
        opacity=".23"
        :filter="paint('shadow')"
      />
      <path
        d="M50 265v17q0 6 11 12L333 428q17 9 34 0l272-134q11-5 11-12v-17L353 130Z"
        :fill="paint('side')"
      />
      <path
        d="M50 261v14q0 6 11 12L333 421q17 9 34 0l272-134q11-5 11-12v-14L353 124Z"
        :fill="paint('edge')"
      />
      <path d="M650 258v17q0 6-11 12L367 421q-8 5-17 5v-35Z" :fill="paint('side')" />
      <path
        d="M60 255 334 120q16-8 32 0l274 135q20 10 0 20L366 410q-16 8-32 0L60 275q-20-10 0-20Z"
        :fill="paint('light')"
        stroke="#fff"
        stroke-width="2.6"
      />
      <g opacity=".75" stroke="#c7d7fc" stroke-width="1">
        <path
          v-for="i in 9"
          :key="i"
          :d="
            'M' +
            (65 + i * 28.5) +
            ' ' +
            (265 - i * 14) +
            'l285 140 M' +
            (635 - i * 28.5) +
            ' ' +
            (265 - i * 14) +
            'l-285 140'
          "
        />
      </g>
      <path
        d="M65 259V150L348 11v111Z"
        :fill="paint('glass')"
        fill-opacity=".49"
        stroke="white"
        stroke-width="2.4"
      />
      <path
        d="M348 122V11l284 139v109Z"
        :fill="paint('glass')"
        fill-opacity=".4"
        stroke="white"
        stroke-width="2.2"
      />
      <path d="M65 150 348 11l284 139M65 150v108m567 0V150" stroke="#94b5ff" stroke-width="2" />
      <path
        d="M363 36 616 160M363 52l253 124M363 69l253 124M363 86l253 124M363 103l253 124"
        stroke="#fff"
        opacity=".8"
      />
      <g transform="matrix(1 -.49 0 1 78 158)">
        <rect width="36" height="43" rx="4" fill="#fff" />
        <rect x="5" y="6" width="25" height="4" rx="2" fill="#6d81fa" />
        <path d="M6 18h23M6 24h13M6 30h18" stroke="#acc1f8" stroke-width="2" />
        <rect x="217" y="-1" width="38" height="33" rx="3" fill="#91a7ff" />
        <path d="M223 22l7-8 6 3 11-11" stroke="#fff" stroke-width="3" stroke-linecap="round" />
      </g>
      <path
        d="M92 284l79 39 26-13 M525 319l62-31v-35M73 278l22 11"
        stroke="#788eff"
        stroke-width="2"
        stroke-dasharray="4 5"
      />
      <circle cx="197" cy="310" r="4" fill="#5875f4" />
      <circle cx="525" cy="319" r="4" fill="#31c7c6" />
      <path
        d="M162 332l22 11M191 346l7 3"
        stroke="#c6fafa"
        stroke-width="3"
        stroke-linecap="round"
      />
      <path d="M481 361l38-18" stroke="#9aaeff" stroke-width="3.5" stroke-linecap="round" />
    </g>
    <!-- Graphics workstation, display and keyboard. -->
    <g v-if="!unit || unit === 'lab' || unit === 'pc'" stroke-linejoin="round">
      <path
        d="M84 246l156-80 117 49-161 81Z"
        fill="#5572d7"
        opacity=".22"
        :filter="paint('shadow')"
      />
      <path d="M113 197v53l64 32v-58Z" :fill="paint('metal')" />
      <path d="M178 223v59l30-15v-48Z" :fill="paint('edge')" />
      <path d="M290 175v56l20-10v-57" :fill="paint('side')" />
      <path d="M156 225v47l32 15v-50Z" :fill="paint('surface')" />
      <path d="M188 237v50l42-21v-49" :fill="paint('metal')" />
      <g transform="matrix(1 -.49 0 1 192 243)">
        <rect width="34" height="15" rx="1" fill="#e2ebff" />
        <rect width="34" height="18" y="17" rx="1" fill="#e2ebff" />
        <path d="M11 7h11m-11 17h11" stroke="#859dea" stroke-width="2.7" stroke-linecap="round" />
      </g>
      <path d="M91 201v10l92 45v-10Z" :fill="paint('edge')" />
      <path d="M183 246v10l165-82v-10Z" :fill="paint('side')" />
      <path
        d="M91 201l165-82 92 45-165 82Z"
        :fill="paint('light')"
        stroke="#fff"
        stroke-width="2"
      />
      <path
        d="M150 208l82-40 48 22-86 40Z"
        fill="#3356b3"
        opacity=".22"
        :filter="paint('shadow')"
      />
      <path d="M169 201l45-22 26 12-45 22v-3Z" fill="#5e78ec" />
      <path d="M169 198l45-22 26 12-45 22Z" :fill="paint('metal')" />
      <path d="M192 166v31l10 5 11-5v-34Z" :fill="paint('edge')" />
      <path d="M201 169v33l12-5v-34Z" :fill="paint('metal')" />
      <g transform="matrix(1 -.49 0 1 121 124)">
        <rect x="-6" y="-8" width="154" height="100" rx="7" :fill="paint('metal')" />
        <rect x="0" y="0" width="154" height="100" rx="7" :fill="paint('light')" stroke="#b1c5f2" />
        <rect x="5" y="5" width="144" height="85" rx="4" :fill="paint('screen')" />
        <circle cx="79" cy="95" r="2" fill="#8699e8" />
        <path
          d="M16 18h25m-25 6h14M16 75h28M16 81h16"
          stroke="#b1cdff"
          stroke-width="2.5"
          stroke-linecap="round"
        />
        <path d="M16 18h7m-7 63h8" stroke="#63f1de" stroke-width="2.5" stroke-linecap="round" />
        <path
          d="M72 10v74M26 46h84M22 63l97-33"
          stroke="#a1c1ff"
          opacity=".36"
          stroke-dasharray="3 3"
        />
        <g stroke="#ccedff" stroke-width="1.25">
          <path d="M49 34l26-14 25 14-25 13Z" fill="#92b7ff" />
          <path d="M49 34l26 13v29L49 62Z" fill="#6689fb" />
          <path d="M100 34 75 47v29l25-14Z" fill="#3fd4d8" />
          <path d="M49 47 75 61l25-14M62 27l25 14v28M88 27 62 41v28" opacity=".8" />
        </g>
        <g transform="translate(118 17)" stroke="#a0b9ff" stroke-linecap="round">
          <path d="M0 0h19M0 6h13M0 12h16M0 18h10M0 24h19" stroke-width="2" />
          <path d="M1 58V50M7 58V44M13 58V48M19 58V39" stroke="#59ebda" stroke-width="3" />
        </g>
      </g>
      <g transform="matrix(1 -.49 1 .49 197 219)">
        <rect y="3" width="65" height="24" rx="3" fill="#768be3" />
        <rect width="65" height="24" rx="3" fill="#dbe6ff" />
        <path
          v-for="i in 3"
          :key="i"
          :d="'M4 ' + i * 5 + 'h57'"
          stroke="#7a95ef"
          stroke-width="3.2"
          stroke-dasharray="4 1.5"
        />
        <path d="M16 20h32" stroke="#7690e4" stroke-width="3" />
        <rect x="75" width="12" height="18" rx="6" fill="#859de3" />
        <rect x="75" y="-3" width="12" height="18" rx="6" fill="white" />
      </g>
    </g>
    <!-- Articulated arm. -->
    <g
      v-if="!unit || unit === 'lab' || unit === 'arm'"
      stroke-linecap="round"
      stroke-linejoin="round"
    >
      <path
        d="M378 241l101-55 119 54-91 53Z"
        fill="#384bba"
        opacity=".24"
        :filter="paint('shadow')"
      />
      <path d="M399 235v19l84 42v-21Z" :fill="paint('metal')" />
      <path d="M483 275v21l88-44v-19Z" :fill="paint('edge')" />
      <path
        d="M399 235l88-43 84 41-88 43Z"
        :fill="paint('light')"
        stroke="white"
        stroke-width="2.5"
      />
      <path d="M496 281l17-8" stroke="white" stroke-width="3" />
      <path d="M440 218v17a45 21 0 0 0 90 0v-17Z" :fill="paint('side')" />
      <ellipse cx="485" cy="218" rx="45" ry="21" :fill="paint('blue')" />
      <path d="M451 205v16a34 15 0 0 0 68 0v-16Z" :fill="paint('metal')" />
      <ellipse cx="485" cy="205" rx="34" ry="16" fill="#edf5ff" />
      <path d="M466 210v-30h38v30q-19 14-38 0" :fill="paint('joint')" />
      <path d="M479 195Q601 125 506 87L444 61" stroke="#2947a7" stroke-width="6" />
      <path d="M492 189l33-77" stroke="#2945bd" stroke-width="41" />
      <path d="M487 183l34-74" stroke="#91a9fb" stroke-width="40" />
      <path d="M484 176l32-66" stroke="white" stroke-width="34" />
      <path d="M503 138l-10 23" stroke="#c8d8ff" stroke-width="12" />
      <path d="M472 188l12 5m25-96 13 5" stroke="#293ca0" stroke-width="43" />
      <circle cx="472" cy="188" r="21.5" :fill="paint('blue')" />
      <circle cx="472" cy="188" r="12" fill="#bdd7ff" />
      <circle cx="472" cy="188" r="7" fill="#5576eb" />
      <path d="M517 99 419 69" stroke="#546be5" stroke-width="38" />
      <path d="M514 96 410 63" stroke="#aabff8" stroke-width="35" />
      <path d="M510 91 410 61" stroke="#edf5ff" stroke-width="29" />
      <path d="M480 78l-49-14" stroke="white" stroke-width="8" />
      <path d="M469 84l-21-6" stroke="#6994f5" stroke-width="5" />
      <circle cx="516" cy="101" r="20" :fill="paint('joint')" />
      <circle cx="506" cy="97" r="19" :fill="paint('blue')" />
      <circle cx="506" cy="97" r="11.5" fill="#b8d1ff" />
      <circle cx="506" cy="97" r="6" fill="#485fcd" />
      <path d="M410 62 366 133" stroke="#3751c4" stroke-width="25" />
      <path d="M404 61 360 130" stroke="#cedbff" stroke-width="25" />
      <path d="M399 58 357 126" stroke="#fff" stroke-width="17" />
      <path d="M402 61l11 4" stroke="#2f46b7" stroke-width="34" />
      <circle cx="402" cy="61" r="17" :fill="paint('blue')" />
      <circle cx="402" cy="61" r="9" fill="#c6dbff" />
      <path d="M369 127v16l-15 6-11-7v-15Z" :fill="paint('joint')" />
      <circle cx="353" cy="128" r="14" :fill="paint('blue')" />
      <circle cx="353" cy="128" r="6.5" fill="#bdcfff" />
      <path d="M355 145v10m-18 9 7-10h24l8 10m0 0v10m-39-10v10" stroke="#26377f" stroke-width="6" />
      <path d="M336 170l20-9 20 9-20 10Z" fill="#a4fff0" />
      <path d="M336 170l20 10v19l-20-10Z" :fill="paint('aqua')" />
      <path d="M376 170l-20 10v19l20-10Z" fill="#0ca2b8" />
      <path d="M337 166v8m39-8v8" stroke="#536ef3" stroke-width="5" />
      <path d="M356 207v23" stroke="#69b6ed" stroke-width="2" stroke-dasharray="3 5" />
      <path
        d="M331 236l25-12 24 12-24 13Z"
        stroke="#6f8ff5"
        stroke-width="1.7"
        stroke-dasharray="4 3"
      />
    </g>
    <!-- Signal equipment on the near bench. -->
    <g v-if="!unit || unit === 'lab' || unit === 'scope'" stroke-linejoin="round">
      <path
        d="M204 309l101-40 144 62-89 53Z"
        fill="#253eb1"
        opacity=".23"
        :filter="paint('shadow')"
      />
      <path d="M232 264v47l128 63v-47Z" :fill="paint('metal')" />
      <path d="M360 327v47l70-35v-47" :fill="paint('edge')" />
      <path d="M241 274v34l110 54v-33Z" fill="#e9f0ff" />
      <path d="M251 288l24 12" stroke="#6b8bf4" stroke-width="4" stroke-linecap="round" />
      <path d="M222 265v10l139 68v-10Z" :fill="paint('edge')" />
      <path d="M361 333v10l78-39v-10Z" :fill="paint('side')" />
      <path
        d="M222 265l78-39 139 68-78 39Z"
        :fill="paint('light')"
        stroke="white"
        stroke-width="2"
      />
      <path d="M265 201l40-19 116 57-40 19Z" fill="#f9fbff" stroke="white" stroke-width="2" />
      <path d="M381 258l40-19v61l-40 20Z" :fill="paint('metal')" />
      <g transform="matrix(1 .49 0 1 265 201)">
        <rect
          width="116"
          height="62"
          rx="4"
          :fill="paint('surface')"
          stroke="#c6d7fc"
          stroke-width="1.5"
        />
        <rect x="5" y="5" width="70" height="50" rx="4" :fill="paint('screen')" />
        <path
          v-for="i in 5"
          :key="i"
          :d="'M10 ' + (i * 8 + 6) + 'h60M' + (i * 10 + 10) + ' 10v41'"
          stroke="#8babff"
          stroke-width=".8"
          opacity=".45"
        />
        <path d="M9 35q7-36 15-11t15 0 15 0 16-8" stroke="#5bfff1" stroke-width="2.4" />
        <path d="M9 43h7V33h12v10h13V33h11v10h13V33h5" stroke="#ffda88" stroke-width="1.6" />
        <rect x="83" y="6" width="24" height="6" rx="2" fill="#96aef9" />
        <circle v-for="i in 2" :key="i" :cx="87 + 15 * (i - 1)" cy="24" r="6.1" fill="#5e76d9" />
        <circle cx="86" cy="23" r="4.8" fill="#f8fdff" />
        <circle cx="101" cy="23" r="4.8" fill="#89eddf" />
        <path d="M82 37h28M82 44h28" stroke="#647ccf" stroke-width="4" stroke-dasharray="6 4" />
        <circle v-for="i in 3" :key="i" :cx="84 + (i - 1) * 10" cy="54" r="3.3" fill="#354582" />
      </g>
      <path
        d="M392 264l20-10m-20 16 20-10m-20 16 20-10"
        stroke="#8299e7"
        stroke-linecap="round"
        stroke-width="2.6"
      />
      <path
        d="M349 296c-12 44-88 5-94-11s13-13 24-4"
        stroke="#4254c0"
        stroke-width="3.2"
        stroke-linecap="round"
      />
      <path d="M271 277l14 7" stroke="#4d63e8" stroke-width="5.5" stroke-linecap="round" />
    </g>
    <g v-if="!unit || unit === 'lab'" stroke-linejoin="round" stroke-linecap="round">
      <g transform="translate(540 47)">
        <path
          d="M-7 67v46l23 12M-10 107l2 6 7-1"
          stroke="#758ff4"
          stroke-width="2"
          stroke-dasharray="3 5"
        />
        <g transform="rotate(10)">
          <rect
            x="-5"
            y="5"
            width="63"
            height="63"
            rx="18"
            fill="#3440c9"
            opacity=".22"
            :filter="paint('shadow')"
          />
          <rect x="2" y="4" width="63" height="63" rx="18" :fill="paint('side')" />
          <rect
            width="63"
            height="63"
            rx="18"
            :fill="paint('blue')"
            stroke="#869dff"
            stroke-width="1.5"
          />
          <path d="M17 32l10 10 19-23" stroke="#fff" stroke-width="7" />
        </g>
      </g>
      <path
        d="M88 82h20m-10-10v20M638 204h19m-9-9v19M427 394h15m-7-7v15"
        stroke="#708dff"
        stroke-width="3"
      />
      <circle cx="51" cy="183" r="6" :fill="paint('aqua')" />
      <circle cx="425" cy="37" r="4" fill="#88a5ff" />
      <path
        d="M48 303l103 51M532 365l126-62M214 49l64-32"
        stroke="#93b5ff"
        stroke-width="1.5"
        stroke-dasharray="4 6"
      />
      <circle cx="151" cy="354" r="3" fill="#abbfff" />
      <circle cx="532" cy="365" r="4" fill="#86a0ff" />
    </g>
  </svg>
</template>
