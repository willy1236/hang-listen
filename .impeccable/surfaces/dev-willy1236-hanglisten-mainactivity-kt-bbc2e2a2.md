---
version: 1
slug: "dev-willy1236-hanglisten-mainactivity-kt-bbc2e2a2"
primary_target: "app/src/main/java/dev/willy1236/hanglisten/MainActivity.kt"
related_targets: ["app/src/main/java/dev/willy1236/hanglisten/PointHistoryScreen.kt"]
---

# 掛聽主畫面與忠誠點數紀錄

Scope: MainActivity.kt 主畫面、PointHistoryScreen.kt 紀錄頁。Mode: Operate。
Audience & job: 威立與朋友，打遊戲、工作或深夜時背景掛多台直播；切回 App 只為確認「正在聽什麼、聲音正不正常」，再調音量或加減台。
Constraints: Material 3 元件與 Android 導覽慣例不變；深夜暗光為主要場景；狀態不只靠顏色。

## Direction contract

THESIS: 每台是一個夜市攤位，燈泡亮著就是在播；拒絕「音樂播放器卡片牆」與「Material 預設清單」。

OWN-WORLD: 深夜藍黑底、鎢絲琥珀燈光，每台一個招牌色，只以細色條或小色標出現。台名用粗黑體，其他文字一律安靜。琥珀只代表播放，紅只代表錯誤。燈泡形狀表達狀態：亮、閃、空心、打叉。全 App 一套字體、三級字級。

STORY: 打開就看到一排燈：亮著的放心，閃的在緩衝，空心的沒開台，打叉的出錯。要處理的那台一眼找得到，處理完就離開。

FIRST VIEWPORT: TopAppBar（掛聽、帳號）→ 正在聽清單：左燈泡＋台名＋一行狀態文字＋音量 → 最近加過單行 → 底部固定迷你播放列（燈泡縮圖、幾台播放中、暫停）與加台輸入列。主要動作在拇指區。

FORM: 夜市燈泡串，grounded list 第 7 名；seed: seed:be4993b3bc9c622c

STEER（威立選定時的要求）: 第一眼視覺不能太重，資訊要直觀。招牌色不做整塊底色，燈泡是每列唯一發光的東西；狀態先用文字講清楚，世界感只當調味。

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance

## Unresolved

- 實作交給 worker；忠誠點數紀錄頁沿用同一世界，結構另定。
