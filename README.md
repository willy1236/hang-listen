# 掛聽（HangListen）

Android App：同時掛多個 Twitch、YouTube 直播，只播聲音，關螢幕、切到別的 App 也會繼續播。Twitch 會跳過插播廣告；登入後掛台也會累積忠誠點數並自動領取額外獎勵。

YouTube 可輸入 `@handle`、頻道網址（`/@handle`、`/channel/UC…`）或直播影片網址（`watch?v=`、`/live/`、`youtu.be/`）。輸入頻道時會自動找它現在在播的直播，下播後再開台也會自動接上。

Twitch 可以直接匿名收聽。要累積忠誠點數，在掛聽按「登入 Twitch」，開啟 [Twitch 啟用頁](https://www.twitch.tv/activate) 輸入代碼並授權，再回到掛聽確認帳號已顯示。

## 建置

1. 用 Android Studio 開啟這個資料夾，等 Gradle Sync 完成
2. 接上手機，按 Run；或執行 `./gradlew assembleDebug`，APK 會在 `app/build/outputs/apk/debug/`

需要 JDK 17 以上（可用 Android Studio 內附的 `jbr`）。依賴版本：AGP 8.7.3、Kotlin 2.1.0、Media3 1.5.1、NewPipeExtractor 0.26.5（JitPack）、compileSdk 35、minSdk 26。
已在 Android 11、14 模擬器上測試過；Twitch 登入、忠誠點數累積與額外獎勵領取已用真實帳號驗證。

執行 `./gradlew testDebugUnitTest` 驗證 Twitch HLS、帳號與忠誠點數邏輯。長插播回復測試可用 `./gradlew assembleDebug assembleDebugAndroidTest` 建置並安裝兩個 APK，再執行 `adb shell am instrument -w dev.willy1236.hanglisten.test/dev.willy1236.hanglisten.TwitchHlsRecoveryTest`。

## 架構

| 檔案 | 作用 |
|---|---|
| `StreamSource.kt` | 把輸入解析成 Twitch 或 YouTube 來源，提供存檔用的 key、顯示名稱與解析音訊網址的入口 |
| `TwitchResolver.kt` | 以匿名或登入身分取播放 token，再從 usher 主清單挑出 `audio_only` 播放清單網址 |
| `TwitchHttp.kt` | Twitch OAuth、GraphQL 和設定檔共用的 HTTP 請求 |
| `TwitchAccount.kt`、`TwitchDevicePoll.kt`、`TwitchTokenSession.kt`、`TwitchTokenVault.kt` | Device Code 登入與輪詢、OAuth 驗證和輪換、Keystore 加密憑證儲存 |
| `StreamPlayback.kt`、`TwitchPlayback.kt` | 將串流接到播放器，管理 Twitch 登入播放、匿名回退及重新嘗試 |
| `TwitchHls.kt`、`TwitchAdFilter.kt` | Twitch 專用 HLS parser，將辨識出的廣告片段標為 HLS gap |
| `TwitchWatchPoints.kt`、`TwitchWatchScheduler.kt` | 依有效播放時間回報 Twitch 觀看，並查詢及領取額外忠誠點數 |
| `TwitchPointsLedger.kt` | 各台忠誠點數餘額、本次掛台增量與頻道自訂的點數名稱 |
| `TwitchPointsHistory.kt`、`TwitchPointsSettings.kt` | 儲存最近 500 筆忠誠點數事件與各頻道的領取開關 |
| `PointHistoryScreen.kt` | 忠誠點數紀錄頁 |
| `AtomicStorage.kt` | 私有檔案的原子寫入 |
| `YouTubeResolver.kt` | 頻道 → `/live` 頁面找出在播的影片 → NewPipeExtractor 取 HLS 主清單 → 挑出分開的音訊播放清單 |
| `PlaybackService.kt` | 前景服務（`mediaPlayback`），裡面每台一個 ExoPlayer；統一管理音訊焦點、通知、斷線重試，並記下正在播的台 |
| `ChannelHistory.kt` | 加過的頻道紀錄（最近加的在前，最多 30 個），存的是 `StreamSource.key` |
| `MainActivity.kt` | Compose UI：Twitch 登入與登出、加台、最近加過的台、各台音量與忠誠點數開關、餘額顯示、全部暫停／停止、電池最佳化提醒 |

重點設計：

- **多台不互搶**：每個 ExoPlayer 都關掉自己的音訊焦點處理（`handleAudioFocus = false`），改由服務統一向系統要一次焦點。來電時全部暫停、結束後自動恢復；其他 App 開始播音樂時全部暫停。
- **只抓音訊**：優先選 Twitch 的 `audio_only` 或 YouTube 的獨立音訊 HLS 清單。只有混合變體時，選頻寬最低的清單並關掉影像軌。
- **Twitch 廣告**：登入後以帳號身分請求播放憑證，讓 Twitch 判定 Turbo 或訂閱權益。Media3 略過標為 gap 的媒體片段，並在插播後出現直播內容時跳到可播的位置。插播期間頻道卡片顯示「插播中」。
- **Twitch 帳號**：憑證由 Android Keystore 加密，存於不參與備份與裝置移轉的私有目錄。App 會驗證並輪換 token；輪換時沿用工作階段。憑證無法恢復時，App 回退匿名播放並提示重新登入。
- **忠誠點數**：以登入身分播放每滿一分鐘就回報觀看，並查詢、領取可用的額外獎勵。插播、緩衝、暫停、重連及匿名播放期間停止計時。移除、下播、換直播場次或登出會清除已累計的時間。登入播放暫時不可用時會標示匿名播放，並在背景重試登入來源。登入後可在各頻道卡關閉忠誠點數，停用的頻道會讓出追蹤名額。頻道卡顯示目前餘額與本次掛台增加的點數，例如「忠誠點數 12,340（+60）」；卡片與紀錄優先使用頻道自訂的點數名稱。最近 500 筆餘額變化、寶箱與觀看回報失敗會保留在「忠誠點數紀錄」，登出時清除。
- **自動重連**：token 過期、斷線、下播都會重新解析；錯誤時退避 5 秒到最多 2 分鐘，未開台則每分鐘檢查一次。
- **背景存活**：前景服務加 `WAKE_MODE_NETWORK`（持有 CPU 與 Wi-Fi wake lock）；滑掉 App 不會停。
- **接著播**：正在播的台與音量會存起來，App 被滑掉、被系統砍掉或重開機後再打開，會自動接著播。按「全部停止」或移除到一台不剩則不會。

## 已知限制

- 播放、忠誠點數及 Device Code 登入使用 Twitch 的非公開介面及 Android TV Client ID。這個 Client ID 屬於 Twitch，Twitch 開放的自有應用註冊流程不提供等效的第一方 TV 授權。Twitch 變更權限或介面時，功能可能失效。
- Android TV 授權若回報 `expires_in=0`，掛聽每小時驗證一次。Twitch 可能要求 TV client secret 才接受 refresh。若無法更新憑證，掛聽會沿用仍有效的 access token，失效後提示重新授權。
- YouTube 靠 NewPipeExtractor 解析，YouTube 改版時要升級它的版本。
- YouTube 只支援直播，一般影片與已結束的直播會顯示未開台。
- 自動領取額外獎勵與跳過廣告屬於 Twitch 使用條款不允許的自動化，帳號有被處置的風險，請自行斟酌。
- 掛聽依清單順序最多追蹤兩個登入播放的 Twitch 台。兩台上限沿用 Twitch-Channel-Points-Miner-v2 的觀察，Twitch 官方沒有公開說明。觀看回報與 bonus 查詢均採同一選台策略。暫停或重連會讓出名額，插播與最初 15 秒的緩衝會保留名額。未選入的台保留已有的計時，重新選入時接著算。Twitch 實際入帳由伺服器決定。App 不處理 Drops。
- 廣告辨識依賴 Twitch 播放清單的標記。跳過廣告時可能短暫靜音或緩衝，主播直接播進節目的廣告無法辨識。Media3 仍可能載入音訊初始化資料或加密金鑰。Twitch 播放使用完整 HLS 片段，直播延遲可能比低延遲模式長。重新建立 HLS 工作階段時，Twitch 可能再次插入 pre-roll。
- 小米、三星等廠牌除了電池最佳化還有各自的背景限制（自啟動、鎖定最近任務），需要手動放行。
- 要支援其他平台，在 `StreamSource` 加一個實作並在 `parse()` 接上即可。

## 授權

[GPL-3.0-or-later](LICENSE)。使用的 NewPipeExtractor 是 GPLv3，因此本專案也以 GPLv3 釋出。
