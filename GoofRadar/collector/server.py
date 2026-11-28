#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
捡漏雷达 · PC 端采集服务（零第三方依赖，Python 3.8+ 直接跑）

作用：
  App 设成「远程模式」后只负责推送和跳转，抓取全部在这里做。
  这样 24h 轮询不被手机后台策略杀、Cookie 只存在电脑上、也方便挂代理池。

启动：
  python server.py --port 8899
  curl "http://127.0.0.1:8899/api/search?platform=xianyu&keyword=iphone13&page=1"

配置 config.json：
  {
    "xianyu_cookie": "_m_h5_tk=xxxx; ...",
    "zhuanzhuan_cookie": "",
    "timeout": 20,
    "proxy": ""
  }
"""
import argparse
import hashlib
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

UA = ("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")

APP_KEY = "34839810"
API = "mtop.taobao.idlemtopsearch.pc.search"
MTop_HOST = "https://h5api.m.goofish.com/h5/%s/1.0/" % API

SEARCH_PAGES = {
    "xianyu": "https://www.goofish.com/search?q=%s",
    "zhuanzhuan": "https://m.zhuanzhuan.com/mzhuanzhuan/zzsearch/index.html?keyword=%s",
    "aihuishou": "https://mall.aihuishou.com/search?keyword=%s",
}

DETAIL = {
    "xianyu": "https://www.goofish.com/item?id=%s",
    "zhuanzhuan": "https://m.zhuanzhuan.com/zzdetail?infoId=%s",
    "aihuishou": "https://www.aihuishou.com/product/%s",
}

ALIAS = {
    "id": ["itemId", "infoId", "item_id", "goodsId", "productId", "tid", "id"],
    "title": ["title", "itemTitle", "goodsTitle", "name", "subject", "showTitle"],
    "price": ["price", "salePrice", "currentPrice", "priceInfo", "reservePrice", "amount"],
    "image": ["picUrl", "imgUrl", "image", "coverUrl", "mainPic", "pic"],
    "seller": ["userNick", "sellerNick", "nick", "userName", "shopName"],
    "region": ["area", "region", "city", "location", "sellerArea", "areaName"],
    "url": ["url", "link", "detailUrl", "itemUrl", "jumpUrl"],
    "end": ["endTime", "auctionEndTime", "expireTime", "deadline"],
}

HERE = os.path.dirname(os.path.abspath(__file__))
CONFIG_PATH = os.path.join(HERE, "config.json")


def load_config():
    cfg = {"xianyu_cookie": "", "zhuanzhuan_cookie": "", "timeout": 20, "proxy": ""}
    if os.path.exists(CONFIG_PATH):
        try:
            with open(CONFIG_PATH, "r", encoding="utf-8") as f:
                cfg.update(json.load(f))
        except Exception as e:
            print("[warn] config.json 读取失败:", e)
    return cfg


CFG = load_config()


def http_get(url, cookie="", referer="", timeout=None):
    req = urllib.request.Request(url)
    req.add_header("User-Agent", UA)
    req.add_header("Accept", "application/json, text/plain, */*")
    req.add_header("Accept-Language", "zh-CN,zh;q=0.9")
    if referer:
        req.add_header("Referer", referer)
    if cookie:
        req.add_header("Cookie", cookie)
    opener = urllib.request.build_opener()
    if CFG.get("proxy"):
        opener = urllib.request.build_opener(
            urllib.request.ProxyHandler({"http": CFG["proxy"], "https": CFG["proxy"]})
        )
    with opener.open(req, timeout=timeout or CFG.get("timeout", 20)) as r:
        raw = r.read()
    return raw.decode("utf-8", "ignore")


def http_post_form(url, form, cookie="", referer=""):
    data = urllib.parse.urlencode(form).encode()
    req = urllib.request.Request(url, data=data, method="POST")
    req.add_header("User-Agent", UA)
    req.add_header("Content-Type", "application/x-www-form-urlencoded")
    if referer:
        req.add_header("Referer", referer)
        req.add_header("Origin", referer.rstrip("/"))
    if cookie:
        req.add_header("Cookie", cookie)
    with urllib.request.urlopen(req, timeout=CFG.get("timeout", 20)) as r:
        return r.read().decode("utf-8", "ignore")


# ---------------- 闲鱼 mtop ----------------

def xianyu_token(cookie):
    m = re.search(r"_m_h5_tk=([0-9a-zA-Z_\-]+)", cookie or "")
    return m.group(1) if m else ""


def xianyu_search(keyword, page):
    cookie = CFG.get("xianyu_cookie", "")
    tk = xianyu_token(cookie)
    if not tk:
        raise RuntimeError("config.json 里 xianyu_cookie 缺少 _m_h5_tk")

    payload = json.dumps({
        "pageNumber": page,
        "keyword": keyword,
        "fromFilter": False,
        "sortValue": "",
        "sortField": "",
        "customDistance": "",
        "searchReqFromPage": "pcSearch",
        "extraFilterValue": "{}",
        "userPositionJson": "{}",
    }, ensure_ascii=False, separators=(",", ":"))

    t = str(int(time.time() * 1000))
    sign = hashlib.md5(("%s&%s&%s&%s" % (tk, t, APP_KEY, payload)).encode()).hexdigest()

    url = MTop_HOST + "?" + urllib.parse.urlencode({
        "jsv": "2.7.2", "appKey": APP_KEY, "t": t, "sign": sign, "v": "1.0",
        "type": "originaljson", "accountSite": "xianyu", "dataType": "json",
        "timeout": "20000", "api": API, "sessionOption": "AutoLoginOnly",
        "valueType": "originaljson",
    })

    body = http_post_form(url, {"data": payload}, cookie, "https://www.goofish.com/")
    obj = json.loads(body)
    ret = (obj.get("ret") or [""])[0]
    if ret and "SUCCESS" not in ret:
        raise RuntimeError("mtop: %s" % ret)
    data = obj.get("data") or {}
    # 先走专用结构，改版后自动退回通用遍历
    return parse_result_list(data, "xianyu") or walk_items(data, "xianyu")


# ---------------- 通用 JSON 解析 ----------------

def walk(node, depth=0, out=None):
    if out is None:
        out = []
    if depth > 14 or len(out) > 2500:
        return out
    if isinstance(node, dict):
        for v in node.values():
            walk(v, depth + 1, out)
        out.append(node)
    elif isinstance(node, list):
        for v in node[:300]:
            walk(v, depth + 1, out)
    return out


def pick(obj, keys):
    for k in keys:
        if k not in obj:
            continue
        v = obj[k]
        if isinstance(v, str) and v.strip():
            return v.strip()
        if isinstance(v, (int, float)):
            return v
        if isinstance(v, dict):
            for kk in ("text", "value", "name", "desc"):
                if isinstance(v.get(kk), str) and v[kk].strip():
                    return v[kk].strip()
        if isinstance(v, list):
            s = "".join(
                (e.get("text", "") if isinstance(e, dict) else str(e)) for e in v[:6]
            )
            if s.strip():
                return s.strip()
    return None


def to_price(v):
    if v is None:
        return 0.0
    if isinstance(v, (int, float)):
        return float(v)
    m = re.search(r"(\d{1,9}(?:\.\d{1,2})?)", str(v).replace(",", ""))
    return float(m.group(1)) if m else 0.0


def map_object(obj, platform, fallback_id=""):
    """把任意对象映射成统一商品结构；fallback_id 用于 ID 在兄弟节点的情况"""
    title = pick(obj, ALIAS["title"])
    if not title or len(title) < 2:
        return None

    iid = pick(obj, ALIAS["id"])
    iid = re.sub(r"\D", "", str(iid)) if iid is not None else ""
    if not iid:
        iid = fallback_id or ""

    price = to_price(pick(obj, ALIAS["price"]))
    if price <= 0 and not iid:
        return None

    end_ts = 0
    try:
        end_ts = int(float(pick(obj, ALIAS["end"]) or 0))
        if end_ts and end_ts < 10_000_000_000:
            end_ts *= 1000
    except Exception:
        end_ts = 0

    url = pick(obj, ALIAS["url"]) or ""
    if not str(url).startswith("http"):
        url = (DETAIL[platform] % iid) if iid else ""

    return {
        "itemId": iid,
        "title": title,
        "price": price,
        "currency": "CNY",
        "imageUrl": pick(obj, ALIAS["image"]) or "",
        "url": url,
        "seller": pick(obj, ALIAS["seller"]) or "",
        "region": pick(obj, ALIAS["region"]) or "",
        "endTime": end_ts,
        "isAuction": bool(end_ts) or ("拍卖" in title or "竞拍" in title),
    }


def walk_items(root, platform):
    items, seen = [], set()
    for obj in walk(root):
        it = map_object(obj, platform)
        if not it:
            continue
        key = it["itemId"] or ("%s|%s" % (it["title"], int(it["price"])))
        if key in seen:
            continue
        seen.add(key)
        items.append(it)
    items.sort(key=lambda x: -x["price"])
    return items[:120]


def parse_result_list(data, platform="xianyu"):
    """
    闲鱼 mtop 专用解析：商品 ID 在 main.clickParam.args.item_id 上，
    exContent 里没有 ID，所以必须成对取值，否则去重会失效。
    """
    out, seen = [], set()
    for el in (data.get("resultList") or []):
        main = (((el or {}).get("data") or {}).get("item") or {}).get("main") or {}
        node = main.get("exContent") or main
        args = ((main.get("clickParam") or {}).get("args") or {})
        fid = re.sub(r"\D", "", str(args.get("item_id") or args.get("id") or ""))

        it = map_object(node, platform, fid)
        if not it:
            continue
        key = it["itemId"] or it["title"]
        if key in seen:
            continue
        seen.add(key)

        if not it["endTime"]:
            blob = json.dumps(node, ensure_ascii=False)
            m = re.search(r"(\d+)\s*天\s*(\d+)\s*小时", blob)
            if m:
                delta = (int(m.group(1)) * 86400 + int(m.group(2)) * 3600) * 1000
                it["endTime"] = int(time.time() * 1000) + delta
                it["isAuction"] = True
        out.append(it)
    return out


# ---------------- H5 页面兜底（转转 / 爱回收） ----------------

def html_search(platform, keyword):
    url = SEARCH_PAGES[platform] % urllib.parse.quote(keyword)
    cookie = CFG.get("zhuanzhuan_cookie", "") if platform == "zhuanzhuan" else ""
    html = http_get(url, cookie=cookie, referer=url)
    return parse_anchors(platform, html)


def parse_anchors(platform, html):
    items, seen = [], set()
    for m in re.finditer(r'<a[^>]+href="([^"]+)"[^>]*>(.*?)</a>', html, re.S | re.I):
        href, inner = m.group(1), m.group(2)
        text = re.sub(r"<[^>]+>", " ", inner)
        text = re.sub(r"\s+", " ", text).strip()
        if len(text) < 6:
            continue
        if not re.search(r"item|detail|product|goods", href):
            continue
        pm = re.search(r"[¥￥]\s*(\d{1,7}(?:\.\d{1,2})?)", text)
        if not pm:
            continue
        iid = ""
        im = re.search(r"(?:id|infoId|goodsId|productId)=(\d{6,})", href)
        if im:
            iid = im.group(1)
        else:
            im = re.search(r"/(\d{6,})", href)
            iid = im.group(1) if im else ""
        key = iid or text
        if key in seen:
            continue
        seen.add(key)
        if href.startswith("//"):
            href = "https:" + href
        items.append({
            "itemId": iid,
            "title": re.sub(r"[¥￥]\s*\d{1,7}(?:\.\d{1,2})?", "", text).strip()[:90],
            "price": float(pm.group(1)),
            "currency": "CNY",
            "imageUrl": "",
            "url": href if href.startswith("http") else (DETAIL[platform] % iid if iid else ""),
            "seller": "",
            "region": "",
            "endTime": 0,
            "isAuction": "拍卖" in text or "竞拍" in text,
        })
        if len(items) >= 80:
            break
    return items


# ---------------- HTTP 服务 ----------------

CACHE = {}
CACHE_TTL = 25


def collect(platform, keyword, page):
    ck = (platform, keyword, page)
    hit = CACHE.get(ck)
    if hit and time.time() - hit[0] < CACHE_TTL:
        return hit[1]

    if platform == "xianyu":
        try:
            items = xianyu_search(keyword, page)
        except Exception as e:
            print("[xianyu] 接口失败，转 H5:", e)
            items = html_search("xianyu", keyword)
    elif platform in ("zhuanzhuan", "aihuishou"):
        items = html_search(platform, keyword)
    else:
        raise RuntimeError("unknown platform")

    CACHE[ck] = (time.time(), items)
    return items


class Handler(BaseHTTPRequestHandler):
    server_version = "GoofRadarCollector/1.0"

    def _json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        try:
            u = urllib.parse.urlparse(self.path)
            q = urllib.parse.parse_qs(u.query)

            if u.path == "/health":
                self._json(200, {"ok": True, "ts": int(time.time())})
                return

            if u.path == "/api/search":
                platform = (q.get("platform") or ["xianyu"])[0]
                keyword = (q.get("keyword") or [""])[0].strip()
                page = int((q.get("page") or ["1"])[0])
                if not keyword:
                    self._json(400, {"error": "keyword required"})
                    return
                if platform not in SEARCH_PAGES:
                    self._json(400, {"error": "unknown platform"})
                    return
                items = collect(platform, keyword, page)
                self._json(200, {
                    "platform": platform,
                    "keyword": keyword,
                    "page": page,
                    "count": len(items),
                    "items": items,
                })
                return

            self._json(404, {"error": "not found"})
        except Exception as e:
            self._json(500, {"error": str(e)})

    def log_message(self, fmt, *args):
        sys.stderr.write("%s - %s\n" % (time.strftime("%H:%M:%S"), fmt % args))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=8899)
    ap.add_argument("--host", default="0.0.0.0")
    args = ap.parse_args()

    print("捡漏雷达采集服务启动：http://%s:%d" % (args.host, args.port))
    print("闲鱼 Cookie：", "已配置" if xianyu_token(CFG.get("xianyu_cookie", "")) else "未配置（将走 H5 兜底）")
    ThreadingHTTPServer((args.host, args.port), Handler).serve_forever()


if __name__ == "__main__":
    main()
