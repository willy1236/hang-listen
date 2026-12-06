---
name: 掛聽 HangListen
description: 同時掛多台直播的純音訊 App；每台一顆燈泡，亮著就是在播。
colors:
  lamp-lit-dark: "#F2B544"
  lamp-lit-light: "#E59A12"
  lamp-filament-dark: "#FFF2C4"
  lamp-filament-light: "#FFE7A3"
  lamp-glow-dark: "#F2B54455"
  lamp-glow-light: "#E59A1244"
  lit-text-dark: "#E9C77C"
  lit-text-light: "#8A5600"
  lamp-off-dark: "#6A6D76"
  lamp-off-light: "#8A8274"
  lamp-fault-dark: "#E0483D"
  lamp-fault-light: "#C8372D"
  error-text-dark: "#F0877E"
  error-text-light: "#B3261E"
  error-container-dark: "#4A1916"
  error-container-light: "#F9DEDC"
  night-ink: "#16181D"
  warm-paper: "#F6F1E7"
  ink-on-night: "#EDE6D6"
  ink-on-paper: "#1E1B16"
  muted-on-night: "#B8B09E"
  muted-on-paper: "#5B5447"
  dock-night: "#1C1F25"
  dock-paper: "#ECE5D7"
  well-night: "#252830"
  well-paper: "#E6DECF"
  well-raised-night: "#2C2F37"
  well-raised-paper: "#DFD6C5"
  hairline-night: "#2E3139"
  hairline-paper: "#D9D1C1"
  control-night: "#CFC6B2"
  control-paper: "#4A4539"
  primary-night: "#EDE6D6"
  primary-paper: "#23252C"
  signboard-violet: "#7B5CB8"
  signboard-sky: "#4F9FB8"
  signboard-teal: "#2F8F86"
  signboard-blue: "#3F74C4"
  signboard-rose: "#C4508A"
  signboard-leaf: "#5E9A3A"
  signboard-mauve: "#A0789A"
  signboard-slate: "#6E7F99"
typography:
  title:
    fontFamily: "Noto Sans CJK TC, sans-serif"
    fontSize: "20sp"
    fontWeight: 700
    lineHeight: "28sp"
  channel-name:
    fontFamily: "Noto Sans CJK TC, sans-serif"
    fontSize: "16sp"
    fontWeight: 700
    lineHeight: "24sp"
  body:
    fontFamily: "Noto Sans CJK TC, sans-serif"
    fontSize: "16sp"
    fontWeight: 400
    lineHeight: "24sp"
  supporting:
    fontFamily: "Noto Sans CJK TC, sans-serif"
    fontSize: "14sp"
    fontWeight: 400
    lineHeight: "20sp"
  label:
    fontFamily: "Noto Sans CJK TC, sans-serif"
    fontSize: "14sp"
    fontWeight: 500
    lineHeight: "20sp"
rounded:
  tag: "2dp"
  banner: "16dp"
  dock: "20dp"
  field: "26dp"
  pill: "9999dp"
spacing:
  xs: "4dp"
  sm: "8dp"
  md: "12dp"
  gutter: "16dp"
  section: "20dp"
components:
  stream-row:
    textColor: "{colors.ink-on-night}"
    typography: "{typography.channel-name}"
    padding: "10dp 4dp 6dp 16dp"
  dock:
    backgroundColor: "{colors.dock-night}"
    rounded: "{rounded.dock}"
  mini-player-pause:
    backgroundColor: "{colors.lamp-lit-dark}"
    textColor: "{colors.night-ink}"
    rounded: "{rounded.pill}"
    size: "48dp"
  mini-player-resume:
    backgroundColor: "{colors.well-raised-night}"
    textColor: "{colors.ink-on-night}"
    rounded: "{rounded.pill}"
    size: "48dp"
  add-input:
    backgroundColor: "{colors.well-night}"
    textColor: "{colors.ink-on-night}"
    typography: "{typography.body}"
    rounded: "{rounded.field}"
  add-button:
    backgroundColor: "{colors.well-raised-night}"
    textColor: "{colors.ink-on-night}"
    rounded: "{rounded.pill}"
  recent-chip:
    backgroundColor: "{colors.well-night}"
    textColor: "{colors.ink-on-night}"
    typography: "{typography.supporting}"
    rounded: "{rounded.pill}"
    height: "36dp"
    padding: "0 14dp 0 10dp"
  reminder-banner:
    backgroundColor: "{colors.well-night}"
    textColor: "{colors.ink-on-night}"
    typography: "{typography.supporting}"
    rounded: "{rounded.banner}"
    padding: "14dp 8dp 4dp 16dp"
  reminder-banner-crash:
    backgroundColor: "{colors.error-container-dark}"
    textColor: "{colors.ink-on-night}"
    rounded: "{rounded.banner}"
  signboard-tag:
    rounded: "{rounded.tag}"
    size: "6dp"
  section-header:
    textColor: "{colors.muted-on-night}"
    typography: "{typography.supporting}"
    height: "48dp"
---

# Design System: 掛聽 HangListen

## Overview

**Creative North Star: "夜市燈泡串"**

每台直播是一個夜市攤位，攤位上一顆燈泡：亮著就是在播，閃的在緩衝，空心的沒開台，打叉的出錯。整個 App 是深夜藍黑底（淺色模式則是暖紙色底）上的一串燈，燈泡是每一列唯一發光的東西，其他一切都安靜退後。世界感只當調味：第一眼必須輕、資訊必須直觀，狀態永遠先用文字講清楚，燈泡與顏色是輔助。

密度是單手、短停留的清單密度：一個 `LazyColumn` 從上到下讀完，主要動作（暫停全部、加台）固定在底部拇指區的 Dock。介面以 Material 3 元件與 Android 導覽慣例為骨架（TopAppBar、DropdownMenu、AlertDialog、Snackbar、predictive back），世界只改顏色語意、字級與幾個自繪元件（Bulb、SignboardTag、細軌 VolumeSlider），不重寫平台行為。

刻意不接 Dynamic Color：桌布取色會蓋掉燈泡的語意色。明確拒絕的參照：「音樂播放器卡片牆」與「Material 預設清單」。

**Key Characteristics:**
- 燈泡形狀與顏色同時編碼狀態，旁邊一定有狀態文字。
- 琥珀只代表播放、紅只代表錯誤；Material primary 改用暖白／墨色，讓預設吃 primary 的元件不會亂花琥珀。
- 每台一個招牌色，只以 6dp 小色標出現，不做底色。
- 全 App 一套系統字體、三級字級。
- 平面、無陰影，深度靠 surface container 色階。

## Colors

藍黑夜色與暖紙兩套 scheme，共用同一組語意：琥珀＝播放、紅＝錯誤、暖白／墨＝一般控制、八色招牌＝辨識台。深色是主場景。

### Primary
- **鎢絲琥珀 Tungsten Amber**（`lamp-lit-dark` / `lamp-lit-light`）：亮燈的燈泡本體、迷你播放列「全部暫停」按鈕的底色（只在有台播放時）。是全 App 唯一的強調色，只能代表「正在播」。
- **燈絲白 Filament**（`lamp-filament-*`）：亮燈燈泡的 radial gradient 高光中心，偏左上（0.4, 0.35）。
- **燈暈 Glow**（`lamp-glow-*`）：亮燈燈泡外圈 2.4 倍半徑的光暈；迷你播放列的 8dp 小燈泡不畫光暈。
- **播放文字琥珀 Lit Text**（`lit-text-*`）：狀態文字「播放中」的顏色。亮燈色本身在淺底上對比不足，所以文字另用加深（淺色 `#8A5600`）或減亮（深色 `#E9C77C`）的版本。

### Secondary
- **斷線紅 Fault Red**（`lamp-fault-*`）：打叉燈泡的填色，叉用 surface 色挖出。
- **錯誤文字紅 Error Text**（`error-text-*`）：錯誤狀態文字、迷你播放列「N 台異常」、破壞性確認按鈕文字（「登出並清除紀錄」「清除」）、點數紀錄的失敗列 icon 與文字。燈泡填色與文字用兩個紅，是為了文字在底色上的可讀性，兩者語意相同。
- **錯誤底 Error Container**（`error-container-*`）：閃退提醒 banner 的底色。

### Tertiary
- **招牌八色**（`signboard-*`）：依頻道 key 的 `String.hashCode` 穩定配色，跨啟動不變。只出現在 6dp 圓角方塊色標，位於台名左側；刻意避開琥珀與紅。

### Neutral
- **夜墨 Night Ink**（`night-ink`）／**暖紙 Warm Paper**（`warm-paper`）：background 與 surface；也是啟動視窗底色（`themes.xml` 的 `window_background`），避免 Compose 接手前閃白。
- **夜字／紙字**（`ink-on-night` / `ink-on-paper`）：台名與主要文字。
- **安靜字**（`muted-on-night` / `muted-on-paper`）：區段標題、非播放狀態文字、點數說明、時間戳、未開台的台名。
- **Dock 底**（`dock-*`）：底部 Dock 與 TopAppBar 捲動後的底色（surfaceContainer）。
- **井色**（`well-*`）：輸入框、最近加過 chip、帳號頭像圓、電池提醒 banner（surfaceContainerHigh）。
- **高井色**（`well-raised-*`）：加入按鈕、暫停後的「全部繼續」按鈕、Switch 開啟軌道（surfaceContainerHighest）。
- **控制色**（`control-*`）：音量滑桿已填軌與 thumb、Switch thumb、帳號頭像字母（Material secondary）。
- **細線**（`hairline-*`）：音量滑桿未填軌、分隔線（outlineVariant）。
- **Primary 暖白／墨**（`primary-*`）：只是讓 Material 預設元件（TextField 游標、TextButton 文字等）落在中性色上，不是品牌色。

### Named Rules
**The 琥珀只代表播放 Rule.** 琥珀出現的地方只有：亮燈與閃燈的燈泡、「播放中」文字、播放中時的全部暫停按鈕。任何裝飾、選取態、連結、進度條都不得用琥珀。Material 的 `tertiary` 雖被映射為琥珀，新元件不得以 tertiary 取色。

**The 紅只代表錯誤 Rule.** 紅只用在錯誤狀態、異常計數、會造成資料損失的確認動作。招牌色池也排除紅。

**The 招牌不做底 Rule.** 招牌色只以 6dp 色標出現，不做列底色、卡片底、邊框或文字色。

**The 不接 Dynamic Color Rule.** 主題固定為 `DarkScheme` / `LightScheme` 跟隨系統深淺色，不使用 `dynamicDarkColorScheme` / `dynamicLightColorScheme`。

## Typography

**Display Font:** 系統預設字體（`FontFamily.Default`，Android 上中文為 Noto Sans CJK TC）
**Body Font:** 同上
**Label/Mono Font:** 無獨立字體

**Character:** 一套系統黑體，不嵌入字體檔；個性完全來自字重對比：台名粗黑，其他一律安靜的常規字。

### Hierarchy
- **Title**（700, 20sp, 28sp）：App 標題「掛聽」、頁面標題、對話框標題。Material 的 display、headline、titleLarge 全部收斂到這一級。
- **Channel Name**（700, 16sp, 24sp）：台名、空狀態主句、帳號選單裡的登入名、點數紀錄的增減量（titleMedium）。單行，超出以省略號截斷。
- **Body**（400, 16sp, 24sp）：輸入框文字、迷你播放列的「N 台播放中」（bodyLarge）。
- **Supporting**（400, 14sp, 20sp）：狀態文字、點數說明、區段標題、日期分組、時間與細節（bodyMedium / bodySmall）。
- **Label**（500, 14sp, 20sp）：按鈕、選單項、Material label 全部角色（labelLarge/Medium/Small、titleSmall）。

### Named Rules
**The 三級字 Rule.** 全 App 只有大（20sp）、中（16sp）、小（14sp）三個字級。新畫面不得引入第四個尺寸；需要強調時改字重，不改字級。

**The 粗體只給台名 Rule.** 在清單中，700 字重只屬於台名與數值結果（點數增減）；狀態、說明、標題列以外的文字都用 400。

## Layout

單欄全寬清單，edge-to-edge，左側 16dp gutter。主畫面由上到下：TopAppBar（pinned scroll，捲動後轉為 Dock 底色）→ 提醒 banner（如有）→「正在聽」區段 → 各台列 →「最近加過」區段（橫向捲動 chip 列）。底部固定 Dock，含迷你播放列與加台輸入列，以 `navigationBars ∪ ime` insets 墊高，鍵盤彈出時跟著上移。清單底部再多留 12dp。

**每台列的節奏：** 燈泡 14dp 置於左欄（頂端下移 5dp 與台名對齊）、14dp 間距、內容欄：招牌色標 + 8dp + 台名 → 狀態文字 → 點數列（如有）→ 音量列（18dp icon + 10dp + 細軌滑桿）。右側 48dp 移除按鈕。列內距上 10dp、下 6dp、右 4dp。

**區段標題** 最小高度 48dp，上 8dp；可在右側帶 TextButton（「全部加回」）。日期分組標題上 20dp、下 4dp。

**間距階**：4 / 8 / 12 / 16 / 20dp；16dp 是水平 gutter，各層 padding 幾乎都落在這組數字上（燈泡列的 10dp、14dp 是對齊燈泡的局部值）。

**排序：** 出錯的台浮到最上方，其餘維持加入順序。

**字級放大：** 版面以單行台名截斷、狀態文字自然換行處理 1.3 倍字級（見 review 截圖 `phone-*-font1.3.png`），不設固定列高。

## Elevation & Depth

完全平面，沒有任何陰影。深度只用 surface container 色階表達：背景（夜墨／暖紙）→ Dock 與捲動後的 TopAppBar（`dock-*`）→ 輸入框、chip、banner（`well-*`）→ 按鈕（`well-raised-*`）。`surfaceTint` 設成背景色，關掉 Material 的 tonal elevation 染色。唯一的「光」是亮燈燈泡自身的 radial glow，那是狀態，不是層級。

### Named Rules
**The 只有燈會發光 Rule.** 陰影、漸層、光暈只屬於亮燈的燈泡。容器、按鈕、卡片一律平面色塊。

## Shapes

形狀語言是「圓」：燈泡是圓、按鈕是圓、chip 與輸入框是膠囊。容器圓角收斂到幾個值：招牌色標 2dp（小到幾乎是方塊，與圓燈泡區隔）、提醒 banner 16dp、Dock 頂端兩角 20dp（底部貼齊螢幕）、輸入框 26dp（近乎膠囊）、chip 與 icon 按鈕全圓。音量軌是 4dp 高、兩端全圓的細線。換頁 predictive back 時頁面圓角隨進度從 0 長到 28dp。

燈泡形狀本身就是狀態編碼（不只靠顏色）：
- **亮 LIT**：實心琥珀 + 燈絲高光 + 外圈光暈（播放中）。
- **閃 FLICKER**：實心琥珀，alpha 在 0.25–0.7 間以 900ms linear 往返（解析中、緩衝中）。
- **暗 DIM**：實心琥珀 alpha 0.45（插播中）。
- **空心 OFF**：1.5dp 描邊圓，`lamp-off-*` 色（已暫停、未開台）。
- **打叉 FAULT**：實心斷線紅，中央以 surface 色畫兩條圓頭斜線（發生錯誤）。

## Components

### Buttons
- **Shape:** icon 按鈕全圓；文字按鈕用 Material TextButton 預設。
- **全部暫停／全部繼續（mini-player-pause / resume）:** 48dp 圓形 FilledIconButton。播放中為琥珀底、墨色 icon（這是琥珀唯一出現在按鈕上的地方，因為它代表「正在播」）；暫停後換成高井色底、夜字 icon、PlayArrow icon。
- **加入（add-button）:** 輸入框尾端的 FilledIconButton，高井色底，未輸入或服務未連線時 disabled。
- **移除:** 每列右側 IconButton，Close icon 用 outline 色（`lamp-off-*` 同值），刻意低調。
- **破壞性確認:** AlertDialog 的 TextButton，文字用錯誤紅，文案寫清後果（「登出並清除紀錄」）。

### Chips
- **最近加過（recent-chip）:** 36dp 高膠囊，井色底，左側 18dp Add icon（安靜字色）+ 6dp + 台名（supporting）。點一下加回、長按觸發 haptic 並從最近加過刪除；兩個動作都帶無障礙 click label。橫向 `LazyRow`，chip 間 8dp。

### Cards / Containers
- **提醒 banner（reminder-banner）:** 16dp 圓角、左右 16dp 外距、上下 4dp。電池提醒用井色底；閃退提醒用錯誤底。內距左 16、上 14、右 8、下 4dp；文字下方右對齊兩個 TextButton（略過 / 主要動作），按鈕文字沿用內容色。
- **沒有卡片。** 台與紀錄都是平鋪的清單列，不包卡片。

### Inputs / Fields
- **加台輸入框（add-input）:** Material TextField，26dp 圓角、井色底，所有狀態（focused / unfocused / disabled / error）的底線 indicator 皆透明。placeholder「Twitch／YouTube 頻道或網址」，`KeyboardType.Uri`、IME Done 即送出。錯誤以 supportingText 顯示在下方（Material error 色），底色不變。
- **音量滑桿（VolumeSlider）:** 取代 Material 預設 16dp 粗軌：4dp 全圓細軌，已填段控制色、未填段細線色，thumb 為 16dp 實心圓（控制色）。不用琥珀。
- **領取點數 Switch:** Material Switch 縮到 0.8 倍，開啟時 thumb 控制色、軌道高井色、外框 outline；不用琥珀。

### Navigation
- **TopAppBar:** 標題「掛聽」左對齊（Title 級）；右側帳號（未登入是 TextButton「登入 Twitch」，登入後是 32dp 井色圓內一個大寫首字母）與 MoreVert 選單（全部停止）。pinned scroll，捲動後底色轉為 Dock 底。
- **帳號選單:** DropdownMenu，頂部顯示登入名（Channel Name）＋「已登入 Twitch」（supporting），分隔線後是「忠誠點數紀錄」（帶 Redeem icon）與「登出」（需確認）。
- **換頁:** 主畫面與點數紀錄頁以 `AnimatedContent` 互換：水平位移 1/4 寬 + 淡入淡出。返回支援 predictive back：頁面隨手勢進度右移最多 32dp、縮到 0.92、圓角長到 28dp。
- **復原:** 移除台、全部停止、刪除最近加過都以 Snackbar（Long）提供「復原」，不先跳確認框。

### 燈泡 Bulb（Signature Component）
Canvas 自繪，見 Shapes 的五種狀態。尺寸：清單列 14dp、空狀態 12dp（三顆空心燈排成一列）、迷你播放列 8dp（不畫光暈，最多 10 顆，依清單順序）。燈泡不帶 semantics，旁邊必有狀態文字（「播放中」「緩衝中」「未開台，每分鐘檢查一次」「發生錯誤，稍後重試 · 原因」）。

### 招牌色標 SignboardTag
6dp、2dp 圓角色塊，放在台名左側，間距 8dp。主畫面與點數紀錄頁都用，讓同一台跨頁可被認出。

### 迷你播放列 MiniPlayer
Dock 頂部一列：小燈泡串（間距 5dp）+ 12dp + 摘要文字（Body 級：「N 台播放中」或「已暫停 · N 台」，有錯誤時接「· N 台異常」並以錯誤紅標出）+ 48dp 暫停按鈕。無台播放時整列隱藏，輸入框上方補 14dp。

### 點數紀錄列
左 20dp icon（Visibility＝觀看、Redeem＝寶箱、ErrorOutline＝失敗，安靜字色或錯誤紅）+ 16dp + 色標與台名 / 「HH:mm · 細節」+ 右側增減量（Channel Name 級，`+,d` 格式）。依當地日期分組，標題為「今天」「昨天」「M月d日 EEEE」。

## Do's and Don'ts

### Do:
- **Do** 讓每台狀態同時有燈泡形狀與文字；新增狀態時先決定它屬於亮、閃、暗、空心、打叉哪一種形狀。
- **Do** 用 `LocalLampColors` 取燈泡語意色、用 `MaterialTheme.colorScheme` 取其餘顏色；新元件的強調一律用控制色（secondary），不用 tertiary。
- **Do** 把深度做成 surface container 色階的一級差，維持平面。
- **Do** 只用三級字（20 / 16 / 14sp），用字重而不是字級建立層次。
- **Do** 把會造成損失的動作做成 Snackbar 復原；無法復原的（登出、清除紀錄）用 AlertDialog 寫清後果，確認文字用錯誤紅。
- **Do** 招牌色只做 6dp 色標，配色由 `signboardColor(channel)` 決定。

### Don't:
- **Don't** 把琥珀用在播放以外的任何地方（選取態、連結、滑桿、Switch、進度、裝飾）。
- **Don't** 把紅用在錯誤與破壞性動作以外，也不要加進招牌色池。
- **Don't** 接 Dynamic Color 或讓桌布配色覆蓋燈泡語意色。
- **Don't** 把台包成卡片牆或給列加招牌色底；燈泡是每列唯一發光的東西。
- **Don't** 加陰影或 tonal elevation 染色。
- **Don't** 嵌入自訂字體或引入第四個字級。
- **Don't** 用 Material 預設的 16dp 粗軌 Slider；音量軌維持 4dp 細線。
- **Don't** 讓燈泡單獨承擔狀態（無文字、無 semantics 的燈泡不可上線）。
