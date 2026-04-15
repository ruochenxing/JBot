---
name: bb-browser-sites
description: Turn any website into a CLI command. 36 platforms, 103 commands — Twitter, Reddit, GitHub, YouTube, Zhihu, Bilibili, Weibo, and more. Uses local's browser directly, no extra extension needed.
metadata: {"jbot":{"emoji":"🕸️","requires":{"bins":["bb-browser"]},"enable":true}}
---

# bb-browser sites — The web as CLI

36 platforms, 103 commands. One-liner structured data from any website using your login state.

## Quick Start

```bash
# First time: pull community adapters
bb-browser site update

# See what's available
bb-browser site list

# See which adapters match your browsing habits
bb-browser site recommend

# Run any adapter via local's browser
bb-browser site reddit/hot --port 9992
bb-browser site hackernews/top 5 --port 9992
bb-browser site v2ex/hot --port 9992
```

## IMPORTANT: Always use --port 9992

Every `bb-browser site` command MUST include `--port 9992` to use local browser:

```bash
# Correct
bb-browser site twitter/search "AI agent" --port 9992
bb-browser site zhihu/hot 10 --port 9992 --json
bb-browser site xueqiu/hot-stock 5 --port 9992 --jq '.items[] | {name, changePercent}'

# Wrong (requires separate Chrome extension)
bb-browser site twitter/search "AI agent" --port 9992
```

## Data Extraction (most common use)

```bash
# Social media
bb-browser site twitter/search "Java" --port 9992
bb-browser site twitter/thread <tweet-url> --port 9992
bb-browser site reddit/thread <post-url> --port 9992
bb-browser site weibo/hot --port 9992
bb-browser site xiaohongshu/search "query" --port 9992

# Developer
bb-browser site github/repo owner/repo --port 9992
bb-browser site github/issues owner/repo --port 9992
bb-browser site hackernews/top 10 --port 9992
bb-browser site stackoverflow/search "async await" --port 9992
bb-browser site arxiv/search "transformer" --port 9992

# Finance
bb-browser site xueqiu/stock SH600519 --port 9992
bb-browser site xueqiu/hot-stock 5 --port 9992
bb-browser site eastmoney/stock "茅台" --port 9992

# News & Knowledge
bb-browser site zhihu/hot --port 9992
bb-browser site 36kr/newsflash --port 9992
bb-browser site wikipedia/summary "Python" --port 9992

# Video
bb-browser site youtube/transcript VIDEO_ID --port 9992
bb-browser site bilibili/search "query" --port 9992
```

## Filtering with --jq

Use `--jq` to extract specific fields (no need for `--json`, it's implied):

```bash
# Just stock names
bb-browser site xueqiu/hot-stock 5 --port 9992 --jq '.items[].name'

# Specific fields as objects
bb-browser site xueqiu/hot-stock 5 --port 9992 --jq '.items[] | {name, changePercent, heat}'

# Filter results
bb-browser site reddit/hot --port 9992 --jq '.posts[] | {title, score}'
```

## View adapter details

```bash
# Check what args an adapter takes
bb-browser site info xueqiu/stock --port 9992

# Search adapters by keyword
bb-browser site search reddit --port 9992
```

## Creating New Adapters

Turn any website into a CLI command:

```bash
# Read the guide
bb-browser guide

# Or just tell me: "turn notion.so into a bb-browser adapter"
# I'll reverse-engineer the API, write the adapter, test it, and submit a PR.
```

## All 36 Platforms

| Category | Platforms |
|----------|-----------|
| Search | Google, Baidu, Bing, DuckDuckGo, Sogou WeChat |
| Social | Twitter/X, Reddit, Weibo, Xiaohongshu, Jike, LinkedIn, Hupu |
| News | BBC, Reuters, 36kr, Toutiao, Eastmoney |
| Dev | GitHub, StackOverflow, HackerNews, CSDN, cnblogs, V2EX, Dev.to, npm, PyPI, arXiv |
| Video | YouTube, Bilibili |
| Entertainment | Douban, IMDb, Genius, Qidian |
| Finance | Xueqiu, Eastmoney, Yahoo Finance |
| Jobs | BOSS Zhipin, LinkedIn |
| Knowledge | Wikipedia, Zhihu, Open Library |
| Shopping | SMZDM |
| Tools | Youdao, GSMArena, Product Hunt, Ctrip |
