# 短剧 HTTP 接口协议（type 4）

这份文档只讲一件事：**短剧页签调用一个 `type=4` 的 HTTP 直连站源时，会发什么请求、你必须返回什么**。每个方法都给完整 URL 和完整响应示例，照抄改数据就能跑通。

适用范围：移动端「短剧」页签里站源类型为 `type=4` 的 HTTP 直连源。Node.js、JAR / JS / PY 爬虫的写法见 [短剧源协议](短剧源协议.md) 与 [短剧详情扩展与互动](短剧详情扩展与互动.md)；`type=0`（XML）与 `type=1`（JSON）走的是同一套参数，只有 `ac` 取值不同，见「八、与 type 0 / type 1 的差别」。

## 一、站源怎么配

```json
{
  "sites": [
    {
      "key": "duanju_api",
      "name": "示例短剧",
      "type": 4,
      "api": "https://api.example.com/drama",
      "category": "短剧",
      "ext": "token=abc123",
      "header": { "User-Agent": "Mozilla/5.0", "Referer": "https://example.com/" }
    }
  ]
}
```

| 字段 | 作用 |
| --- | --- |
| `type` | 固定 `4`，走 HTTP 直连通道 |
| `api` | 接口根地址，本文所有示例都基于 `https://api.example.com/drama` |
| `category` / `genre` | 写 `短剧`、`shortdrama` 或 `short_drama` 即自动进入短剧页签；`category` 也兼容中文键 `类型`；名称含“短剧”“短劇”“漫短”或独立的“短”标记（如 [短]）或在设置里手动指派同样可以进入 |
| `ext` | 原样作为 `extend` 参数附加到**每一个**请求（下文的 `extend=token=abc123` 就是它） |
| `header` | JSON 对象，作为请求头附加到该源的**全部**请求（播放地址的头另由 `play` 返回） |
| `categories` | 可选，限定剧场里显示哪些分类（按 `type_name` 或 `type_id` 匹配），为空表示全显示 |

## 二、通用约定

| 项 | 约定 |
| --- | --- |
| 请求方法 | 全部是 `GET`，参数走 query string，不需要 POST |
| 响应格式 | JSON 文本（UTF-8；响应头没写 charset 时按 UTF-8 解码） |
| 超时 | 连接 15 秒、读取 30 秒，单次调用整体上限 90 秒 |
| 失败怎么表达 | 返回 `{"error": "文案"}` 或 `{"msg": "文案"}`；不含 `list` / `url` 的 `error` 会被当成失败，页面直接展示该文案 |
| 成功但没数据 | 返回 `{"list": []}`，客户端按「没有下一页 / 没有内容」处理，不报错 |
| 影片 ID | 就是 `vod_id` 字符串，客户端不做任何转换，原样回传 |
| `extend` | 站源配了 `ext` 时，每个请求都带 `extend=<ext 原文>` |
| 怎么区分方法 | `home` 只看 `filter`，`play` 看 `play` + `flag`，其余都看 `ac`：列表/搜索/详情用 `ac=detail`，扩展方法用 `ac=<方法名>`（评论固定 `ac=comment`） |

## 三、方法总表

| 方法 | 请求关键参数 | 返回 |
| --- | --- | --- |
| `home` | `filter=true` | `class`、`list`、`filters` |
| `homeVod` | `ac=detail` | `list`；只在 `home` 的 `list` 为空时兜底调用 |
| `category` | `ac=detail`、`t`、`pg`、`ext` | `list`、`page`、`pagecount`、`total` |
| `search` | `ac=detail`、`wd`、`pg` | 同 `category` |
| `detail` | `ac=detail`、`ids` | `list[0]`：条目字段 + 线路 + 选集 + 详情快照 |
| `play` | `play`、`flag` | `url`、`qualities`、`danmaku`、`header` |
| `comment` | `ac=comment`、`ids`、`pg`、`page` | `list`、`total`、`hasMore` |
| `dramaInfo` | `ac=dramaInfo`、`id`、`series_id` | 详情快照对象 |
| `dramaReview` | `ac=dramaReview`、`id`、`series_id`、`cursor`、`count` | `list`、`cursor`、`has_more`、`total` |
| `dramaActor` | `ac=dramaActor`、`actor_id`、`celebrity_id`、`user_id` | 影人资料 + `works` |
| `danmaku` | `ac=danmaku`、`ids`、`id`、`url` | 弹幕 XML，或指向 XML 的地址 |
| `action` | `ac=action`、`action`、`value` | 交互卡片 JSON，见「十五」 |

调用顺序（一次完整观影）：

```
home ──> category（推荐分类不请求，直接用 home.list）/ search
        │
        ├─> detail（列表点进）──> play（每集播前）──> danmaku（仅当 play 没带弹幕）
        │                    └─> dramaInfo（仅当 vod_detail.lazy = true）
        │                    └─> comment（进某集 500ms 后拉第 1 页预览）
        │
        └─> dramaReview / dramaActor（用户点进剧评页、影人页时才请求）
```

## 四、home：剧场分类 + 首页推荐

**请求**

```
GET https://api.example.com/drama?filter=true&extend=token=abc123
```

| 参数 | 说明 |
| --- | --- |
| `filter=true` | 固定带，表示想要筛选条件定义（可以忽略） |
| `extend` | 站源 `ext`，没配就不带 |

**响应**

```json
{
  "class": [
    { "type_id": "1", "type_name": "都市", "style": { "type": "rect", "ratio": 0.72 } },
    { "type_id": "2", "type_name": "古装" },
    { "type_id": "3", "type_name": "悬疑", "style": "list" }
  ],
  "list": [
    {
      "vod_id": "1001",
      "vod_name": "闪婚后总裁每天都在吃醋",
      "vod_pic": "https://img.example.com/1001.jpg",
      "vod_remarks": "全 80 集",
      "vod_year": "2026",
      "vod_content": "一场意外的闪婚……",
      "type_name": "都市",
      "style": { "type": "rect", "ratio": 0.72 }
    },
    {
      "vod_id": "1002",
      "vod_name": "重生之我在古代开饭馆",
      "vod_pic": "https://img.example.com/1002.jpg",
      "vod_remarks": "更新至 45 集",
      "vod_year": "2026",
      "type_name": "古装"
    }
  ],
  "filters": {
    "1": [
      { "key": "年份", "name": "年份", "init": "2026", "value": [ { "n": "全部", "v": "" }, { "n": "2026", "v": "2026" }, { "n": "2025", "v": "2025" } ] },
      { "key": "地区", "name": "地区", "value": [ { "n": "全部", "v": "" }, { "n": "内地", "v": "cn" } ] }
    ],
    "2": [
      { "key": "年份", "name": "年份", "value": [ { "n": "全部", "v": "" }, { "n": "2026", "v": "2026" } ] }
    ]
  }
}
```

**`class[]` 字段**

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `type_id` | 是 | 分类 ID，后续 `category` 请求的 `t` 就是它 |
| `type_name` | 是 | 分类名，页签上显示的文字 |
| `style` | 否 | 该分类下海报样式：`"rect"` / `"oval"`（同 `"circle"`）/ `"list"`，或 `{"type":"rect","ratio":1.33}`；不写按默认竖版 0.72 |

**`list[]` 条目字段**

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `vod_id` | 是 | 影片 ID，也接受 `id` |
| `vod_name` | 是 | 片名，也接受 `name` |
| `vod_pic` | 否 | 封面，也接受 `cover` |
| `vod_remarks` | 否 | 角标文字，如「全 80 集」 |
| `vod_content` | 否 | 简介 |
| `vod_year` | 否 | 年份；也可以填「爆剧」这种短标签，会渲染成高亮小标 |
| `type_name` | 否 | 类型名 |
| `vod_actor` / `vod_director` | 否 | 演员 / 导演文本 |
| `vod_tag` | 否 | `folder` 或 `cover` 表示这是文件夹，点击后以该 `id` 再请求 `category` 下钻 |
| `style` | 否 | 单条海报样式，优先级低于分类与站源配置 |

**`filters` 字段（可选）**

键是分类 `type_id`，值是该分类的筛选组数组；每个组 `{ "key", "name", "value": [{ "n", "v" }], "init" }`，`init` 命中 `v` 或 `n` 时作为默认选中项。用户改筛选后，客户端把 `{"年份":"2026","地区":"cn"}` 这种键值对 Base64 后放进 `category` 的 `ext` 参数传回给你，怎么解析由你决定。

**注意**

- `list` 只用来填「推荐 / 精选」分类。推荐分类点进去**不会**再发 `category` 请求，直接用这份 `list`。
- `list` 为空时客户端会再发一次 `ac=detail`（`homeVod`）兜底拿推荐位；两次都空就显示空态。
- 返回的分类里已经叫「推荐」「精选」，或 `type_id` 就是 `recommend` 时，不会再自动补一个推荐分类。

## 五、category：分类列表（分页）

**请求**

```
GET https://api.example.com/drama?ac=detail&t=1&pg=1&ext=eyLkvr3nrYciOiIyMDI2In0%3D&extend=token=abc123
```

| 参数 | 说明 |
| --- | --- |
| `ac` | 固定 `detail` |
| `t` | 分类 ID，即 `home.class[].type_id`；文件夹下钻时是文件夹条目的 `vod_id` |
| `pg` | 页码，从 `1` 开始 |
| `ext` | 筛选条件 JSON 的 Base64（`Base64.NO_WRAP`），没选筛选时是 `{}` 的 Base64 |
| `extend` | 站源 `ext` |

`ext` 解出来等于：

```json
{ "年份": "2026", "地区": "cn" }
```

**响应**

```json
{
  "list": [
    {
      "vod_id": "1001",
      "vod_name": "闪婚后总裁每天都在吃醋",
      "vod_pic": "https://img.example.com/1001.jpg",
      "vod_remarks": "全 80 集",
      "vod_year": "2026",
      "type_name": "都市"
    },
    {
      "vod_id": "1007",
      "vod_name": "八零媳妇有点辣",
      "vod_pic": "https://img.example.com/1007.jpg",
      "vod_remarks": "全 60 集",
      "vod_year": "2026",
      "type_name": "都市"
    }
  ],
  "page": 1,
  "pagecount": 12,
  "total": 238
}
```

| 字段 | 必填 | 缺省行为 |
| --- | --- | --- |
| `list` | 是 | 没有 `list` 视为失败，页面显示请求错误 |
| `page` | 否 | 用请求里的 `pg` |
| `pagecount` / `pageCount` | 否 | `list` 非空时假定还有下一页；`list` 为空时判定到底，停止翻页 |
| `total` | 否 | 用 `list` 的条数 |

**注意**

- 翻页停止条件：`list` 为空，或 `pg >= pagecount`。要控制总页数就老老实实返回 `pagecount`。
- 同一个 `vod_id` 在同一页里重复会被去重（按 ID，ID 为空时按片名）。
- 版本相同的条目必须有稳定 `vod_id`，否则历史、收藏、播放进度对不上。

## 六、search：搜索

**请求**

```
GET https://api.example.com/drama?ac=detail&wd=%E9%97%AA%E5%A9%9A&pg=1&extend=token=abc123
```

| 参数 | 说明 |
| --- | --- |
| `ac` | 固定 `detail` |
| `wd` | 关键词，已 URL 编码 |
| `pg` | 页码，从 `1` 开始 |

**响应**：与 `category` 完全一致。

```json
{
  "list": [
    {
      "vod_id": "1001",
      "vod_name": "闪婚后总裁每天都在吃醋",
      "vod_pic": "https://img.example.com/1001.jpg",
      "vod_remarks": "全 80 集",
      "vod_year": "2026"
    }
  ],
  "page": 1,
  "pagecount": 1,
  "total": 1
}
```

搜索页只展示第一页加「共找到 N 部」的计数，`total` 给准一点体验更好；给不出就省掉，按 `list` 条数算。

## 七、detail：详情 + 线路 + 选集 + 详情快照

**请求**

```
GET https://api.example.com/drama?ac=detail&ids=1001&extend=token=abc123
```

| 参数 | 说明 |
| --- | --- |
| `ac` | 固定 `detail` |
| `ids` | 影片 ID（单个） |

**响应（推荐写法：结构化线路）**

```json
{
  "list": [
    {
      "vod_id": "1001",
      "vod_name": "闪婚后总裁每天都在吃醋",
      "vod_pic": "https://img.example.com/1001.jpg",
      "vod_remarks": "全 80 集",
      "vod_year": "2026",
      "vod_content": "一场意外的闪婚……",
      "type_name": "都市",
      "vod_play_sources": [
        {
          "name": "高清线路",
          "flag": "hd",
          "episodes": [
            { "name": "第1集", "url": "1001-hd-1" },
            { "name": "第2集", "url": "1001-hd-2" },
            { "name": "第3集", "url": "1001-hd-3" }
          ]
        },
        {
          "name": "备用线路",
          "flag": "backup",
          "episodes": [
            { "name": "第1集", "url": "1001-bk-1" },
            { "name": "第2集", "url": "1001-bk-2" }
          ]
        }
      ],
      "vod_detail": {
        "title": "闪婚后总裁每天都在吃醋",
        "cover": "https://img.example.com/1001.jpg",
        "color": "#C8342B",
        "intro": "一场意外的闪婚，让两个陌生人被迫同居……",
        "sub_titles": ["都市", "甜宠", "2026"],
        "score": "8.6",
        "season": "第 1 季",
        "tags": [ { "text": "完结" }, { "text": "独播" } ],
        "stats": [ { "label": "播放", "value": "1.2 亿" }, { "label": "收藏", "value": "86 万" } ],
        "record": "网剧审字（2026）第 0123 号",
        "celebrities": [
          { "id": "a1", "name": "张三", "avatar": "https://img.example.com/a1.jpg", "role": "饰 顾言", "user_id": "u1" }
        ],
        "reviews": [
          { "id": "r1", "author": "影评人甲", "text": "节奏很快，一口气看完。", "star": 8.5, "likes": 128 }
        ],
        "review_count": 42,
        "reviews_cursor": "c0",
        "reviews_has_more": true,
        "lazy": false
      }
    }
  ]
}
```

**响应（也支持 TVBox 老写法）**

```json
{
  "list": [
    {
      "vod_id": "1001",
      "vod_name": "闪婚后总裁每天都在吃醋",
      "vod_play_from": "高清线路$$$备用线路",
      "vod_play_url": "第1集$1001-hd-1#第2集$1001-hd-2$$$第1集$1001-bk-1#第2集$1001-bk-2"
    }
  ]
}
```

`vod_play_url` 规则：先按 `$$$` 拆线路，再按 `#` 拆集，每集是 `名称$地址`；没有 `$` 时整段当地址。

**`vod_play_sources[]` 字段**

| 字段 | 说明 |
| --- | --- |
| `name` | 线路显示名，缺省依次回退到 `show`、`flag`、「线路N」 |
| `flag` | 线路标识，播放时原样回传给 `play` 的 `flag`；缺省等于显示名 |
| `episodes[]` | 选集数组，元素 `{ "name", "url" }`；`url` 为空的集会被丢弃，全空的线路整条丢弃 |

**`vodFlags` / `vod_flags`（可选）**：想单独控制线路的显示名和播放标识时用，结构同 `vod_play_sources`，优先级高于 `vod_play_sources`：

```json
{
  "vodFlags": [
    { "show": "高清线路", "flag": "backend_v5", "episodes": [ { "name": "第1集", "url": "1001-hd-1" } ] }
  ]
}
```

**`vod_detail` 详情快照**（对象或 JSON 字符串都行，完整字段见「十一、dramaInfo」）

- 有效判据：`title`、`intro`、`celebrities` 三项**全空**视为无效快照（比如上游返回 `{"code":500,"msg":"失败"}`），详情页按「没有扩展详情」展示。
- `lazy: true` 表示这份快照不完整，进详情页时会再发一次 `dramaInfo` 补全；补全失败就保留原快照。
- 补全接口不参与分集数据，线路与选集永远以 `detail` 为准。

**注意**

- 顶层必须有 `list` 数组且至少一条；没有就按失败处理，有 `msg` 就展示 `msg`。
- `detail` 返回的条目字段会覆盖列表页带过来的片名、封面、简介、年份（空值不覆盖）。

## 八、与 type 0 / type 1 的差别

只有 `ac` 的取值不同，其它参数与返回一致：

| 项 | `type=4` / `type=1` | `type=0` |
| --- | --- | --- |
| `detail` / `category` / `search` 的 `ac` | `detail` | `videolist` |
| 响应格式 | JSON | JSON 或传统 XML（`<rss><list><video>`） |
| 是否请求 `play` | 请求 | 不请求 |

还有一个关键差别在播放：**`type=0` 和 `type=1` 不会请求 `play`**，直接把选集里的 `url` 当播放地址用；`type=4` 会请求 `play`（见下一节），所以 `type=4` 想做动态地址、带请求头、带弹幕的播放，都从 `play` 给。

## 九、play：播放地址（每集播前）

**请求**

```
GET https://api.example.com/drama?play=1001-hd-1&flag=hd&extend=token=abc123
```

| 参数 | 说明 |
| --- | --- |
| `play` | 该集在 `detail` 里给出的 `url` 原文（不是影片 ID） |
| `flag` | 线路标识，即 `vod_play_sources[].flag` / `vodFlags[].flag` |

**响应**

```json
{
  "url": "https://cdn.example.com/1001/ep1_1080.m3u8?expire=1790000000",
  "quality": "1080P",
  "qualities": [
    { "name": "1080P", "url": "https://cdn.example.com/1001/ep1_1080.m3u8?expire=1790000000" },
    { "name": "720P", "url": "https://cdn.example.com/1001/ep1_720.m3u8?expire=1790000000" }
  ],
  "danmaku": "https://api.example.com/danmaku/1001/1.xml",
  "header": { "Referer": "https://example.com/", "User-Agent": "Mozilla/5.0" }
}
```

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `url` | 是 | 播放地址。也可以写成成对数组 `["1080P","url1","720P","url2"]`（标签、地址交错），此时按画质列表处理并播放第一档 |
| `qualities` / `quality` | 否 | 画质数组，元素 `{ "name" }`（也认 `quality` 作名字）与 `"url"`；名字或地址为空的档位被丢弃 |
| `quality` | 否 | 当前档位名（字符串）；缺省取画质列表第一档 |
| `danmaku` / `danmu` | 否 | 弹幕 XML 地址或内联 XML，见「十四」 |
| `header` / `headers` | 否 | 播放请求头；支持对象、对象数组，或序列化好的 JSON 字符串 |

**注意**

- 没有 `url` 就按失败处理，展示 `msg`（没有就给「未取得播放地址」）。
- 播放结果按「接口地址 + 站源配置 + 线路标识 + 该集地址」缓存 2 分钟；地址里带 `expire` / `expires` / `expiry` / `exp` 参数（Unix 秒或毫秒）时会提前失效。
- 播放失败会用同一地址重试一次，再失败就提示切集或换源。
- 切集前会预取后面两集的 `play`，所以这个接口要够快（建议 1 秒内返回）。

## 十、comment / commentContent：逐集评论

**请求**

```
GET https://api.example.com/drama?ac=comment&ids=1001%2C1001-hd-1&pg=1&page=1&extend=token=abc123
```

| 参数 | 说明 |
| --- | --- |
| `ac` | 固定 `comment`（`commentContent` 也发 `ac=comment`） |
| `ids` | `影片ID,该集url`，逗号分隔，顺序固定；第二段可能为空（没有该集地址时只传影片 ID） |
| `pg` / `page` | 页码，从 `1` 开始，两个都带、值相同 |

**响应**

```json
{
  "list": [
    {
      "id": "c1",
      "author": { "name": "用户甲", "avatar": "https://img.example.com/u2.jpg" },
      "content": "这一集的结尾太爽了",
      "timeText": "2026-03-01 21:10",
      "likeCount": 15,
      "replyCount": 2,
      "images": ["https://img.example.com/c1-1.jpg"],
      "replies": [
        {
          "id": "c1-1",
          "authorName": "用户乙",
          "authorAvatar": "",
          "content": "同感",
          "replyTo": { "name": "用户甲" }
        }
      ]
    },
    {
      "id": "c2",
      "authorName": "用户丙",
      "authorAvatar": "https://img.example.com/u3.jpg",
      "content": "第 3 集什么时候更",
      "timeText": "2026-03-01 20:02",
      "likeCount": 0,
      "replyCount": 0
    }
  ],
  "total": 87,
  "page": 1,
  "hasMore": true,
  "pageSize": 10
}
```

**成功判据（重要）**：返回必须含 `list` 数组，**并且**含 `hasMore`、`has_more`、`pageSize`、`pageCount`、`pagecount`、`version` 里至少一项。不满足就当成「该源没实现评论」，评论入口直接隐藏，10 分钟内不再请求。

**条目字段**

| 字段 | 说明 |
| --- | --- |
| `id` | 稳定 ID，用于去重与列表 key；缺失时按内容哈希兜底 |
| `author.name` / `author.avatar` | 作者信息；也接受顶层 `authorName` / `authorAvatar` |
| `content` | 正文 |
| `replyTo.name` | 被回复人，有值时渲染成「回复 @某人：正文」 |
| `images` | 图片数组，元素是字符串或 `{"url": "..."}` |
| `timeText` | 时间文本，同一年时只显示 `MM-DD` |
| `likeCount` | 点赞数，`0` 不显示 |
| `replyCount` / `replies` | 回复数与回复列表，可展开，最多 5 层 |
| `total` | 顶层总数，播放页评论气泡上的数字就是它 |

**分页与频率**

- 列表键也接受 `comments`、`items` 两种命名。
- 是否有下一页依次看 `hasMore`、`has_more`、`pageCount`、`pagecount`；都没有就当没有下一页。
- 进入某一集 500 毫秒后请求一次第 1 页做预览（气泡数字），用户点开评论面板时复用这份缓存，10 分钟内有效。
- 协议只读：不支持发表评论、点赞、回复，客户端对这些操作一律提示不支持。

## 十一、dramaInfo：详情补全

只在 `vod_detail.lazy = true` 时调用，返回结构与 `vod_detail` 完全相同。

**请求**

```
GET https://api.example.com/drama?ac=dramaInfo&id=1001&series_id=1001&extend=token=abc123
```

| 参数 | 说明 |
| --- | --- |
| `ac` | 固定 `dramaInfo` |
| `id` / `series_id` | 影片 ID，两个都传、值相同 |

**响应**

```json
{
  "title": "闪婚后总裁每天都在吃醋",
  "cover": "https://img.example.com/1001.jpg",
  "color": "#C8342B",
  "intro": "一场意外的闪婚，让两个陌生人被迫同居。他以为自己在施舍，她以为自己在还债……",
  "sub_titles": ["都市", "甜宠", "2026"],
  "score": "8.6",
  "score_icon": "https://img.example.com/star.png",
  "season": "第 1 季",
  "tags": [ { "text": "完结", "icon": "https://img.example.com/tag1.png" } ],
  "badges": [ { "text": "独播", "intro": "本剧在示例短剧平台独家播出" } ],
  "stats": [ { "label": "播放", "value": "1.2 亿" }, { "label": "收藏", "value": "86 万" } ],
  "record": "网剧审字（2026）第 0123 号",
  "celebrities": [
    { "id": "a1", "name": "张三", "avatar": "https://img.example.com/a1.jpg", "role": "饰 顾言", "user_id": "u1", "intro": "演员简介" }
  ],
  "reviews": [
    { "id": "r1", "author": "影评人甲", "avatar": "https://img.example.com/u1.jpg", "text": "节奏很快。", "star": 8.5, "badge": "优质剧评", "time": "2026-03-01", "likes": 128, "replies": 6 }
  ],
  "review_count": 42,
  "reviews_cursor": "c0",
  "reviews_has_more": true,
  "lazy": false
}
```

| 字段 | 说明 |
| --- | --- |
| `title` / `cover` | 标题、封面；空时用列表页的片名与封面 |
| `color` | 主色 `#RRGGBB`，详情页背景与强调色；非法值回退默认红 |
| `intro` | 剧情简介，超过 3 行折叠 |
| `sub_titles` | 副标题数组，按 `·` 拼在标题下面 |
| `score` / `score_icon` | 评分（`0`–`10`，大于 5 时按 10 分制换算星标）、评分图标 |
| `season` | 季数标识 |
| `tags[]` | 标签，元素取 `text`、`icon` |
| `badges[]` | 角标，元素取 `text`、`icon`、`intro`；有 `intro` 时点击弹说明 |
| `stats[]` | 数据条目，元素取 `label`、`value`，横向分栏 |
| `record` | 备案号，页尾展示 |
| `celebrities[]` | 演员，元素取 `id`、`name`、`avatar`、`role`、`user_id`、`intro` |
| `reviews[]` | 剧评预览，最多展示 3 条 |
| `review_count` | 剧评总数 |
| `reviews_cursor` | 剧评分页游标首页值 |
| `reviews_has_more` | 是否还有更多剧评 |
| `lazy` | 为 `true` 表示这份还不完整，会再调一次 `dramaInfo` |

**注意**：`title`、`intro`、`celebrities` 三项全空会被丢弃，等于没实现这个方法。

## 十二、dramaReview：剧评列表

用户点详情页「全部剧评」时调用。

**请求**

```
GET https://api.example.com/drama?ac=dramaReview&id=1001&series_id=1001&cursor=&count=10&extend=token=abc123
```

| 参数 | 说明 |
| --- | --- |
| `ac` | 固定 `dramaReview` |
| `id` / `series_id` | 影片 ID，两个都传 |
| `cursor` | 游标；首页为空串，之后传上一页返回的 `cursor` |
| `count` | 每页条数，默认 10 |

**响应**

```json
{
  "list": [
    {
      "id": "r1",
      "author": "影评人甲",
      "avatar": "https://img.example.com/u1.jpg",
      "text": "八十集没有一处注水，节奏快到不敢快进。",
      "star": 8.5,
      "badge": "优质剧评",
      "time": "2026-03-01",
      "subtitle": "第 1 季",
      "likes": 128,
      "replies": 6
    },
    {
      "id": "r2",
      "author": "路人乙",
      "text": "女主台词有点赶，但瑕不掩瑜。",
      "star": 7,
      "time": "2026-02-28"
    }
  ],
  "cursor": "c1",
  "has_more": true,
  "total": 42
}
```

| 字段 | 说明 |
| --- | --- |
| `list` | 必填，剧评数组 |
| `cursor` | 下一页游标；缺省视为没有下一页 |
| `has_more` | 是否还有更多；同时要求本页有数据、且出现新条目或游标变化才继续翻 |
| `total` | 剧评总数，页头显示 |
| `id` / `author` / `avatar` / `text` | 必需度最高：**条目至少要有一个带正文 `text` 或作者 `author`**，否则整份结果按「未实现」丢弃 |
| `star` / `badge` / `time` / `subtitle` / `likes` / `replies` | 星标（大于 5 按 10 分制）、角标、时间与补充说明（按 `·` 拼接）、点赞数、回复数（`0` 不展示） |

## 十三、dramaActor：影人资料

用户点演员头像进影人页时调用，同时用于详情页「相关作品」区。

**请求**

```
GET https://api.example.com/drama?ac=dramaActor&actor_id=a1&celebrity_id=a1&user_id=u1&name=%E5%BC%A0%E4%B8%89&avatar=https%3A%2F%2Fimg.example.com%2Fa1.jpg&extend=token=abc123
```

| 参数 | 说明 |
| --- | --- |
| `ac` | 固定 `dramaActor` |
| `actor_id` / `celebrity_id` | 影人 ID，即快照里 `celebrities[].id`，两个都传 |
| `user_id` | 影人在源站内的用户 ID，可取快照里的 `user_id` |
| `name` / `avatar` | 快照里的名字与头像，供兜底；`intro` 这类长文本不会传 |

**响应**

```json
{
  "name": "张三",
  "avatar": "https://img.example.com/a1.jpg",
  "intro": "1998 年出道，代表作……",
  "gender_text": "男",
  "tags": [ { "text": "实力派", "icon": "https://img.example.com/tag.png" } ],
  "honors": [ { "text": "最佳男主角", "intro": "2025 年度颁奖" } ],
  "rank_title": "影人榜第 12 位",
  "works": [
    { "id": "1001", "name": "闪婚后总裁每天都在吃醋", "cover": "https://img.example.com/1001.jpg", "remarks": "全 80 集" },
    { "id": "1099", "name": "八零媳妇有点辣", "cover": "https://img.example.com/1099.jpg", "remarks": "全 60 集" }
  ]
}
```

| 字段 | 说明 |
| --- | --- |
| `name` / `avatar` / `intro` | 为空时回退快照里的同名值 |
| `gender_text` / `rank_title` | 性别文本、榜位文案 |
| `tags[]` / `honors[]` | 标签（`text`、`icon`）、荣誉（`text`、`intro`） |
| `works[]` | 参演作品，元素带 `id` 才可点击直接播放；详情页「相关作品」取列表页第一位演员的 `works`，最多 12 部并排除当前影片 |

**注意**：`name` 与 `works` 都空等于没实现。结果按「接口 + 站源 + 影人」缓存，不用怕重复请求。

## 十四、danmaku / danmu：逐集弹幕

两种触发方式，任意满足一种就有弹幕：

1. `play` 响应里带 `danmaku`（别名 `danmu`）——**推荐**，省一次请求；
2. `play` 没带时，播放器会按集再问一次 `ac=danmaku`。

**请求**

```
GET https://api.example.com/drama?ac=danmaku&ids=1001%2C1001-hd-1&id=1001&url=1001-hd-1&extend=token=abc123
```

| 参数 | 说明 |
| --- | --- |
| `ac` | 固定 `danmaku` |
| `ids` | `影片ID,该集url`，与评论一致 |
| `id` | 影片 ID，等同 `ids[0]` |
| `url` | 该集 url，等同 `ids[1]` |

**响应（方式一：直接回 XML）**

```xml
<i>
  <d p="12.34,1,25,16777215">这一集好短</d>
  <d p="48.00,1,25,16711680">前方高能</d>
  <d p="73.5,1,25,16777215">别走开，还有彩蛋</d>
</i>
```

**响应（方式二：回 JSON）**

```json
{ "danmaku": "https://api.example.com/danmaku/1001/1.xml" }
```

`danmaku`、`danmu`、`url`、`xml` 四个键都认，取第一个非空值；值既可以是内联 XML（以 `<` 开头），也可以是地址。

**XML 契约**：`p` 属性按逗号分段，客户端只用第 1 段（出现时间，秒，可带小数，`<= 0` 的丢掉）和第 4 段（颜色，十进制整数，取低 24 位；缺省白色）。文本为空或超过 80 字的条目会被丢弃，结果按时间升序。

**注意**

- 只有「短剧详情播放页」显示弹幕，瀑布流播放不显示。
- 取到的结果按「站源 + 影片 + 该集 url」缓存 10 分钟；两次都拿不到就按「没实现」静默 10 分钟，不会每集都来问一次。
- 弹幕颜色会被播放器的弹幕外观设置重新上色（可关闭原色、也可固定配色/渐变），所以颜色别当成唯一信息载体。

## 十五、action：动作卡片（可选）

列表条目带 `vod_tag: "action"` 或 `vod_action` 非空时，点击会当成交互卡片处理（比如「登录」「换地址」按钮）。这类条目不会进瀑布流，只会出现在分类/搜索列表里。

**请求**

```
GET https://api.example.com/drama?ac=action&action=login&extend=token=abc123
```

| 参数 | 说明 |
| --- | --- |
| `ac` | 固定 `action` |
| `action` | 条目里的 `vod_action` 原文 |
| `value` | 用户在弹出的输入框/菜单里提交的值；首次点击时不带 |

**响应（简单提示）**

```json
{ "toast": "已切换到备用线路" }
```

**响应（弹一个输入框）**

```json
{
  "type": "input",
  "title": "登录",
  "tip": "请输入账号",
  "msg": "登录后才能看完整剧集",
  "actionId": "login_submit",
  "id": "account"
}
```

**弹窗类型与最小字段**

| `type` | 关键字段 | 用户确认后回传什么 |
| --- | --- | --- |
| `input`（默认） | `title`、`tip`、`msg`、`actionId`、`id`（输入框键名，默认 `value`）、`value`（预填）、`imageUrl`、`qrcode`、`selectData`（下拉候选，`名称$值#名称$值`） | `value` = `{"<id 键名>":"用户输入"}` |
| `multiInput` | `title`、`msg`、`input: [{ "id", "tip", "value" }]` | `value` = `{"<id>":"值", …}` |
| `menu` | `title`、`msg`、`option: [{ "name", "action", "selected" }]` | `action` = 选中项的 `action`，无 `value` |
| `select` | `title`、`msg`、`option: [{ "name", "action", "selected" }]`（多选） | `value` = `{"selected":["action1","action2"]}` |
| `msgbox` | `title`、`msg` 或 `htmlMsg`（去标签后显示）、`imageUrl` | 只带原来的 `action` |
| `browser` | `url`、`title` | 直接开内置网页，不回调 |

**响应（跳转类）**：`actionId` 用保留值即可

| `actionId` | 效果 |
| --- | --- |
| `__refresh__` | 刷新当前列表 |
| `__detail__` | 带 `ids` 跳到该影片详情 |
| `__self_search__` | 带 `tid` 当关键词跳到搜索 |
| `__copy__` | 复制 `text` 到剪贴板 |
| `__keep__` | 保留弹窗并提示 `msg` |

## 十六、客户端的请求节奏与缓存

| 行为 | 说明 |
| --- | --- |
| 进短剧页签 | 每个源请求一次 `home`；推荐分类直接用 `home.list`，不发 `category` |
| 切分类 / 翻页 | `category` 从 `pg=1` 开始，`list` 为空或到 `pagecount` 停止 |
| 切集 | `play` 按「接口 + 站源 + 线路 + 该集地址」缓存 2 分钟；进集位置后预取后面两集 |
| 评论 | 进集 500ms 后拉第 1 页预览；首页结果缓存 10 分钟；判据不过按「未实现」静默 10 分钟 |
| 弹幕 | `play` 没带才请求；结果缓存 10 分钟；拿不到静默 10 分钟 |
| 影人 | 结果按「接口 + 站源 + 影人」缓存 |
| 剧评 / 详情补全 | 不缓存，每次进入都请求 |
| 接口切换 | 所有在飞的请求会被丢弃，不会串到新接口的数据 |

## 十七、排查表

| 现象 | 排查方向 |
| --- | --- |
| 短剧页签里看不到这个源 | 站源 `category`（或 `类型`） / `genre` 是否写了 `短剧`，或名称含“短剧”“短劇”“漫短”或独立的“短”标记（如 [短]），或在设置里手动指派 |
| 分类页签是空的 | `home` 是否返回 `class` 数组；`categories` 配了的话会不会把返回的分类全过滤掉 |
| 推荐分类里没内容 | `home.list` 是否为空；为空时 `ac=detail` 兜底是否也返回了 `list` |
| 一直往下翻不停 | 返回里补 `pagecount`；`list` 为空表示到底 |
| 点进详情报「详情加载失败」 | `detail` 顶层要有 `list`，至少一条，且带 `vod_id`；报错文案来自 `msg` |
| 详情页没有选集 | `vod_play_sources[].episodes[].url` 不能为空；或 `vod_play_url` 里的 `$`、`#`、`$$$` 拼错 |
| 详情页没有演员/剧评区 | `vod_detail` 是否有效；`title`、`intro`、`celebrities` 全空会被忽略 |
| 详情页一直转圈加载 | `vod_detail.lazy = true` 时会调 `dramaInfo`，确认它返回得动 |
| 播放报「未取得播放地址」 | `play` 必须返回 `url`（或 `qualities` 里带地址），并且 `play`/`flag` 两个参数都得处理 |
| 播放 403 / 404 | 从 `play` 返回 `header`（Referer、UA），地址里带时效参数的注意 `expire` 单位是秒或毫秒 |
| 评论入口不出现 | 返回必须含 `list` 且含 `hasMore`/`pageSize`/`pageCount`/`version` 之一 |
| 评论只有第一页 | 补 `hasMore` 或 `pageCount`；两者都缺就当没有下一页 |
| 评论数一直是 0 | 预览读顶层 `total` |
| 剧评点了「全部」没反应 | `dramaReview` 要返回 `list`，且条目至少带 `text` 或 `author` |
| 影人页没有作品 | `dramaActor` 的 `works[]` 元素必须带 `id` |
| 弹幕不显示 | `play.danmaku` 或 `ac=danmaku` 至少一个要返回；内容必须是 XML 或指向 XML 的地址，JSON 弹幕不解析 |
| 弹幕颜色全白 | `p` 第 4 段要是十进制 RGB 整数，不是十六进制字符串 |
| 中文乱码 | 响应头带 `Content-Type: application/json; charset=utf-8`，或确保 body 是 UTF-8 |

## 十八、源码入口

| 位置 | 职责 |
| --- | --- |
| [app-mobile/.../data/shortdrama/ShortDramaRepository.kt](../../app-mobile/src/main/java/com/github/tvbox/osc/mobile/data/shortdrama/ShortDramaRepository.kt) | 请求拼装（`httpCall` / `extensionQuery`）、响应解析、评论与弹幕缓存 |
| [app-mobile/.../ui/shortdrama/ShortDramaHomeViewModel.kt](../../app-mobile/src/main/java/com/github/tvbox/osc/mobile/ui/shortdrama/ShortDramaHomeViewModel.kt) | 剧场分类、分类列表分页、推荐分类复用 `home.list` |
| [app-mobile/.../ui/shortdrama/ShortDramaFeedLoader.kt](../../app-mobile/src/main/java/com/github/tvbox/osc/mobile/ui/shortdrama/ShortDramaFeedLoader.kt) | 瀑布流取数、过滤动作条目与文件夹 |
| [app-mobile/.../ui/shortdrama/ShortDramaPlayer.kt](../../app-mobile/src/main/java/com/github/tvbox/osc/mobile/ui/shortdrama/ShortDramaPlayer.kt) | 播放、弹幕加载、评论预览 |
| [app-mobile/.../data/action/MobileActionHandler.kt](../../app-mobile/src/main/java/com/github/tvbox/osc/mobile/data/action/MobileActionHandler.kt) | `ac=action` 请求与交互卡片解析 |
