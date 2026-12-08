# 演唱會搜尋引擎（DS Group 1）

> 資料結構課程小組專案 — *Let's Beat Google!*
> 針對「演唱會資訊」打造的垂直領域搜尋引擎：先向 Tavily 取得候選網站，再用自訂的樹狀計分演算法重新排序，把真正有內容的售票／場館／活動資訊站排到前面。

## 專案簡介

一般搜尋引擎搜尋「歌手名 + 演唱會」時，前幾名常是內容空洞的新聞短訊、過期場次或轉載農場文。本專案把 Google 這類通用搜尋引擎當成「海選」，再用我們針對演唱會領域設計的評分方式，**整站爬取、建樹、計分、重新排名**。

輸入一個歌手（或團體）名稱，系統會：

1. 自動補上「演唱會」並向 Tavily 取得最多 18 筆候選網站（排除 Wikipedia、YouTube、KKBOX、Spotify、TikTok 等影音／百科站）
2. 對每個網站建立網頁樹（深度 2、每節點最多 2 個子頁面）
3. 依關鍵字權重與長度正規化計算分數，並以後序走訪將子頁面分數加總
4. 過濾 0 分網站，依分數由高到低排序
5. 從第一輪前 3 名網站自動萃取相關關鍵字，擴充查詢後再跑第二輪（Query Expansion）

## 課程階段對照

| Stage | 內容 | 本專案實作 |
|---|---|---|
| 0 | Keyword Counting | `WordCounter`：以 Jsoup 抓取網頁、移除 HTML 標籤，統計關鍵字次數與總字數 |
| 1 | Page Ranking | `WebPage`：加權計分 + 對數長度正規化 |
| 2 | Site Ranking | `WebNode` / `WebTree`：多層級爬取、樹狀結構、深度衰減、整站平均分 |
| 3 | Refine the rank of Google | `TavilySearchService`：以關鍵字取得候選網站（原 Google 部分改用 Tavily API），再套用 Stage 2 重新排名 |
| 4 | Semantics Analysis | `SearchEngineService`：從高分網站萃取高頻詞，擴充關鍵字並迭代第二輪搜尋 |
| 5 | Publish Online / App | Spring Boot 後端 + 前端搜尋頁（`/api/search`） |
| 6 | Compare with LLM | 規劃中：與 ChatGPT / Gemini 的回答比較 |

## 計分方式

### 單頁分數（Stage 1）

```
PageScore = Σ (Count_i × Weight_i) / log10(TotalWords)
```

- `Count_i`：關鍵字 i 在網頁純文字中的出現次數
- `Weight_i`：關鍵字權重
- 除以 `log10(總字數)`：避免長文章只靠字數多就得高分；對數比直接除以長度溫和，不會過度懲罰長篇內容
- 總字數少於 10 時，直接使用原始分數，避免除以接近 0 的值

### 整站分數（Stage 2）

```
nodeScore(n) = PageScore(n) + 0.5 × Σ nodeScore(child)
SiteScore    = nodeScore(root) / 網站樹的頁面總數
```

子頁面每深一層折半（第 1 層 ×0.5、第 2 層 ×0.25），首頁最重要；最後除以頁面總數取平均，避免「子頁面很多、但多數與演唱會無關」的網站靠數量占便宜。

### 關鍵字權重表

| 類別 | 範例 | 權重 |
|---|---|---|
| 使用者輸入的歌手名 | 例如 `aespa` | 30 |
| 售票平台 | 拓元、tixCraft、KKTIX、寬宏、年代售票、ibon售票 | 20 |
| 購票資訊 | Live Nation、售票時間、座位圖 | 15 |
| 場館 | 台北大巨蛋、台北小巨蛋、高雄巨蛋、高雄國家體育場 | 12 |
| 活動資訊 | 票價、演出地點、演出時間、演出日期、VIP區、tickets | 10 |
| 一般詞 | tour、concert、見面會、巡迴、fanmeeting | 5 |

### Stage 4：關鍵字自動擴展

1. 取第一輪排名前 3 的網站（標題 + 內文）
2. 用正規表示式擷取 2–4 字的連續中文詞
3. 排除與既有關鍵字重疊的詞（例如已有「巡迴」就略過「巡迴演出」）
4. 以 `HashMap` 統計詞頻，用 `PriorityQueue`（Max-Heap）取出前 3 名
5. 加入權重表，並把最高頻的新詞接到查詢字串，進行第二輪建樹與計分
6. 若第一輪沒有結果或萃取不到新詞，直接回傳第一輪結果

## 使用的資料結構

| 資料結構 | 用途 |
|---|---|
| N-ary Tree（`WebNode`、`WebTree`） | 表示網站首頁與子頁面的階層關係 |
| `HashSet<String>` | 記錄已造訪的網址，避免循環連結造成無窮迴圈 |
| `HashMap<String, Integer>` | 詞頻統計 |
| `PriorityQueue`（Max-Heap） | 取出高頻關鍵字 |
| `ArrayList` + 排序 | 依分數重新排名 |
| 後序走訪 / 前序走訪 | 後序用於累計分數、前序用於印出樹狀結構 |

## 系統架構

```
瀏覽器（前端搜尋頁）
   │  GET /api/search?keyword=...
   ▼
SearchController
   ▼
SearchEngineService ── TavilySearchService ──▶ Tavily API
   │  對每個候選網站
   ▼
WebTree ─▶ WebNode ─▶ WebPage ─▶ WordCounter（Jsoup）
   │
   └─ Stage 4：萃取關鍵字 → 擴充查詢 → 第二輪
```

## 專案結構

```
demo/
├── pom.xml
└── src/main/
    ├── java/com/example/demo/
    │   ├── controller/SearchController.java
    │   ├── service/SearchEngineService.java
    │   ├── service/TavilySearchService.java
    │   └── model/  Keywords, WordCounter, WebPage, WebNode, WebTree
    └── resources/static/   前端頁面
```

## 執行方式

環境需求：JDK 17+（依專案 `pom.xml` 設定為準）、Maven（專案內附 `mvnw`）、Tavily API Key。

```bash
cd demo
# 設定 Tavily API Key（依 TavilySearchService 讀取的設定方式填入）
./mvnw spring-boot:run
```

啟動後開啟 <http://localhost:8080>，輸入歌手名稱即可搜尋。修改程式後需重新啟動伺服器再重新整理頁面。

## 已知限制

- 大型售票網站（如拓元、寬宏）可能有反爬蟲機制，部分網站會連線失敗，系統會略過並繼續處理其他網站
- Stage 4 的詞彙萃取採用正規表示式而非斷詞套件，英文詞組與雜訊的處理還有改進空間
- 逐一爬取網站較慢，後續可用多執行緒平行處理與結果快取加速

## 後續規劃

- 在前端顯示分數、頁面數、網站樹與 Stage 4 擴展出的關鍵字
- 加入平行爬取與快取
- Stage 6：與 ChatGPT / Gemini 的答案進行比較

## 專案連結

GitHub：<https://github.com/dyy201/DS_Group1>
