# 演唱會搜尋引擎（DS Group 1）

> 資料結構課程小組專案 — *Let's Beat Google!*
> 針對「演唱會資訊」的垂直領域搜尋引擎：先向 Tavily 取得候選網站，再用自訂的整站樹狀計分重新排序，把真正有內容的售票、場館與活動資訊站排到前面。

## 專案簡介

一般搜尋引擎搜尋「歌手名 + 演唱會」時，前幾名常是內容空洞的新聞短訊、過期場次或轉載文章。本專案把搜尋 API 當成「海選」，再用針對演唱會領域設計的權重，**整站爬取、建樹、計分、重新排名**。

輸入歌手（或團體）名稱後，系統會：

1. 自動在查詢後補上「演唱會 2026 OR 2027」，向 Tavily 取得最多 20 筆候選網站（只排除 pinterest.com）
2. 對每個網站建立網頁樹（深度 2、每個節點最多 2 個子頁面）
3. 依關鍵字權重與長度正規化計算單頁分數，再以後序走訪累計整站分數
4. 過濾整站分數未超過 50 的網站，其餘由高到低排序
5. 從第一輪前 5 名網站自動萃取相關關鍵字，加入權重表並擴充查詢，進行第二輪搜尋（Query Expansion）

## 課程階段對照

| Stage | 內容 | 本專案實作 |
|---|---|---|
| 0 | Keyword Counting | `WordCounter`：以 `URLConnection` 讀取網頁 HTML，統計關鍵字次數與總字數 |
| 1 | Page Ranking | `WebPage`：加權計分 + 對數長度正規化 |
| 2 | Site Ranking | `WebNode` / `WebTree`：多層級爬取、樹狀結構、深度衰減、整站平均分 |
| 3 | Refine the rank of Google | `TavilySearchService`：以關鍵字取得候選網站（原 `Google.java` 改用 Tavily API），再套用 Stage 2 重新排名 |
| 4 | Semantics Analysis | `SearchEngineService`：從高分網站萃取高頻詞，擴充關鍵字並迭代第二輪搜尋 |
| 5 | Publish Online / App | Spring Boot 後端（`/api/search`）+ `static/index.html` 搜尋頁 |
| 6 | Compare with LLM | 規劃中：與 ChatGPT / Gemini 的回答比較 |

## 計分方式

### 單頁分數（Stage 1）

```
PageScore = Σ (Count_i × Weight_i) / log10(TotalWords)
```

- `Count_i`：關鍵字 i 在網頁內容中的出現次數（轉小寫後比對）
- `Weight_i`：關鍵字權重，可為負數（用來扣過期資訊的分）
- `TotalWords`：目前以網頁 HTML 內容的字元數計算
- 除以 `log10(TotalWords)`：避免長文章只靠字數多就得高分；對數比直接除以長度溫和，不會過度懲罰長篇內容
- 總字數少於 10 時，直接使用原始分數

### 整站分數（Stage 2）

```
nodeScore(n) = PageScore(n) + 0.5 × Σ nodeScore(child)
SiteScore    = nodeScore(root) / 網站樹的頁面總數
```

子頁面每深一層折半（第 1 層 ×0.5、第 2 層 ×0.25），首頁最重要；最後除以頁面總數取平均，避免「子頁面很多、但多數與演唱會無關」的網站靠數量占便宜。

### 關鍵字權重表

| 類別 | 範例 | 權重 |
|---|---|---|
| 核心詞 | 見面會、巡迴、演唱會 | 70 |
| 英文巡演詞 | world tour、tour、concert、fanmeeting | 40 |
| 使用者輸入的歌手名 | 例如 `aespa` | 30 |
| 售票平台 | 拓元、tixCraft、KKTIX、寬宏、年代售票、ibon售票、Live Nation | 20 |
| 購票與場館資訊 | tickets、演出地點、演出時間、演出日期、票價、VIP區、台北小巨蛋、台北大巨蛋、高雄巨蛋、高雄國家體育場 | 5 |
| 目標年份 | 2026、2027 | +40 |
| 過期資訊 | 2016 到 2025、演出結束、2026年1月到10月 | -40 |

### Stage 4：關鍵字自動擴展

1. 取第一輪排名前 5 的網站（標題 + 內容）
2. 用正規表示式 `[\u4e00-\u9fa5]{2,5}` 擷取連續中文詞，並以 `HashMap` 統計詞頻
3. 用 `PriorityQueue`（Max-Heap）依詞頻由高到低取出，出現次數少於 2 次就停止
4. 排除與既有關鍵字重疊或互相包含的詞（例如已有「巡迴」就略過「巡迴演出」）
5. 權重為 `min(出現次數 × 2, 25)`，最多萃取 5 個
6. 把新關鍵字加入權重表，並把最高頻的前兩個新詞接到查詢字串，進行第二輪建樹與計分
7. 若第一輪沒有結果或萃取不到新詞，直接回傳第一輪結果

## 各 Class 的功能

| Class | 功能 |
|---|---|
| `Keywords` | 儲存關鍵字名稱與權重 |
| `WordCounter` | 讀取網頁 HTML，統計關鍵字出現次數與總字數；有獨立的 `main` 可單獨測試 Stage 0 |
| `WebPage` | 代表單一網頁（網址、標題、內容、單頁分數），負責計算單頁分數 |
| `WebNode` | 樹的節點（父節點、子節點清單、節點分數），負責後序累計分數與計算平均分 |
| `WebTree` | 代表整座網站，負責建樹（`buildTree(maxDepth, maxChildren)`）、避免重複造訪、計分與印出樹狀結構 |
| `TavilySearchService` | 呼叫 Tavily API，回傳「標題 → 網址」 |
| `SearchEngineService` | 核心流程：權重表、第一輪分析、Stage 4 萃取、第二輪分析與排序 |
| `SearchController` | 提供 `GET /api/search?query=...` |
| `DemoApplication` | Spring Boot 啟動類別 |
| `Google.java` | 早期以 Jsoup 爬取 Google 搜尋結果的版本，已被 Tavily 取代，僅保留紀錄 |

## 使用的資料結構

| 資料結構 | 用途 |
|---|---|
| N-ary Tree（`WebNode`、`WebTree`） | 表示網站首頁與子頁面的階層關係 |
| `HashSet<String>` | 記錄已造訪的網址，避免循環連結造成無窮迴圈 |
| `HashMap<String, Integer>` | 詞頻統計 |
| `PriorityQueue`（Max-Heap） | 取出高頻關鍵字 |
| `ArrayList` + 比較器排序 | 依分數重新排名 |
| 後序走訪 / 前序走訪 | 後序用於累計分數，前序用於印出樹狀結構 |

## 系統架構

```
瀏覽器（static/index.html）
   │  GET /api/search?query=...
   ▼
SearchController
   ▼
SearchEngineService ── TavilySearchService ──▶ Tavily API
   │  對每個候選網站
   ▼
WebTree ─▶ WebNode ─▶ WebPage ─▶ WordCounter
   │
   └─ Stage 4：萃取關鍵字 → 擴充查詢 → 第二輪
```

## 專案結構

```
DS_Group1/
├── Google.java                      早期 Google 爬取版本
├── jsoup-1.23.2.jar
└── demo/
    ├── pom.xml
    └── src/main/
        ├── java/com/example/demo/
        │   ├── DemoApplication.java
        │   ├── controller/SearchController.java
        │   ├── service/SearchEngineService.java
        │   ├── service/TavilySearchService.java
        │   └── model/  Keywords, WordCounter, WebPage, WebNode, WebTree
        └── resources/
            ├── application.properties
            └── static/index.html
```

## 執行方式

環境需求：JDK 21、Maven（專案內附 `mvnw`）、Tavily API Key。

1. 在 `demo/src/main/resources/` 建立 `application-secret.properties`（已加入 `.gitignore`，不會上傳），填入金鑰：

   ```properties
   tavily.apiKey=你的_Tavily_API_Key
   ```

2. 啟動專案：

   ```bash
   cd demo
   ./mvnw spring-boot:run
   ```

3. 開啟 <http://localhost:8080>，輸入歌手名稱即可搜尋。

修改 `static/index.html` 後重新整理頁面即可；修改 Java 程式後需重新啟動伺服器。

## 已知限制

- 部分售票網站有反爬蟲機制，會連線失敗而被略過
- `WordCounter` 統計的是 HTML 原始碼，標籤、script 與 meta 的文字也會被算入，總字數也包含標籤
- 每個頁面會連線兩次（建樹時解析連結一次，計分時再讀一次），加上逐一爬取，速度較慢
- 建樹時沒有檢查是否同網域，外部連結也可能成為子頁面
- Stage 4 以正規表示式與統計為主，沒有使用斷詞工具，仍可能萃取到網站固定用語等雜訊
- 回傳格式為「標題 → 網址」，若兩個網站標題相同，後者會覆蓋前者

## 後續規劃

- 前端顯示分數、頁面數、網站樹與 Stage 4 擴展出的關鍵字
- 加入平行爬取與快取
- Stage 6：與 ChatGPT / Gemini 的答案進行比較
