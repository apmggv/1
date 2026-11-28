# -*- coding: utf-8 -*-
"""
采集器自检（不需要联网、不需要 Cookie）：

    python selftest.py

验证四件事：
  1. mtop 签名用的 md5 行为正常；
  2. 闲鱼 mtop 结构解析（标题/价格/地区/ID/拍卖识别）；
  3. 改版后的通用遍历兜底解析；
  4. H5 页面 <a> 卡片解析（转转/爱回收通道）。
"""
import hashlib
import sys

import server

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass


SAMPLE = {
    "ret": ["SUCCESS::调用成功"],
    "data": {
        "resultList": [
            {"data": {"item": {"main": {
                "exContent": {"title": "iPhone 13 128G 国行 九成新", "area": "广东 深圳",
                              "userNick": "数码小铺", "picUrl": "https://img.alicdn.com/a.jpg",
                              "price": [{"text": "¥"}, {"text": "2999"}]},
                "clickParam": {"args": {"item_id": "812345678901"}}}}}},
            {"data": {"item": {"main": {
                "exContent": {"title": "AirPods Pro 2 未拆封", "area": "浙江 杭州",
                              "userNick": "耳机仓库",
                              "price": [{"text": "¥"}, {"text": "1,299"}]},
                "clickParam": {"args": {"item_id": "812345678902"}}}}}},
            {"data": {"item": {"main": {
                "exContent": {"title": "闲置相机 拍卖 剩余 1 天 2 小时", "area": "北京",
                              "userNick": "老相机",
                              "price": [{"text": "¥"}, {"text": "500"}]},
                "clickParam": {"args": {"item_id": "812345678903"}}}}}},
        ]
    },
}


def t_sign():
    payload = '{"pageNumber":1}'
    a = hashlib.md5(("tk&1700000000000&%s&%s" % (server.APP_KEY, payload)).encode()).hexdigest()
    b = hashlib.md5(("tk&1700000000000&%s&%s" % (server.APP_KEY, payload)).encode()).hexdigest()
    assert len(a) == 32 and a == a.lower(), "md5 格式异常"
    assert a == b, "签名不稳定"
    assert hashlib.md5(b"abc").hexdigest() == "900150983cd24fb0d6963f7d28e17f72", "md5 实现异常"
    print("[1/4] 签名函数 OK ->", a)


def t_mtop():
    items = server.parse_result_list(SAMPLE["data"], "xianyu")
    for it in items:
        print("      ", it["itemId"], "|", it["price"], "|", it["title"],
              "|", it["region"], "|", "AUC" if it["isAuction"] else "-")
    assert len(items) == 3, "商品条数不对：%d" % len(items)
    assert sorted(i["price"] for i in items) == [500.0, 1299.0, 2999.0], \
        "价格解析不对：%s" % [i["price"] for i in items]
    assert all(i["itemId"] for i in items), "商品 ID 丢失"
    assert sum(1 for i in items if i["isAuction"]) == 1, "拍卖标记不对"
    assert all(i["url"].startswith("https://www.goofish.com/item?id=") for i in items), "详情链接不对"
    print("[2/4] mtop 结构解析 OK，共 %d 条" % len(items))


def t_generic():
    """模拟平台改版：字段名变了但语义还在，走通用遍历"""
    fake = {"resp": {"data": {"list": [
        {"goodsTitle": "索尼 A7M3 机身", "salePrice": "7800", "infoId": "77553311",
         "areaName": "上海"},
        {"goodsTitle": "尼康 Z6 二手", "salePrice": "6500", "infoId": "77553312"},
    ]}}}
    items = server.walk_items(fake, "zhuanzhuan")
    for it in items:
        print("      ", it["itemId"], "|", it["price"], "|", it["title"])
    assert len(items) == 2, "通用解析条数不对：%d" % len(items)
    assert items[0]["price"] == 7800.0, "高价排序/解析不对"
    print("[3/4] 通用遍历兜底 OK，共 %d 条" % len(items))


def t_html():
    html = (
        '<ul><li><a href="https://m.zhuanzhuan.com/zzdetail?infoId=99887766">'
        '<img src="x.jpg"><span>iPhone 12 128G 黑色</span><span>¥2380</span></a></li>'
        '<li><a href="https://m.zhuanzhuan.com/zzdetail?infoId=99887767">'
        '<span>华为 Mate40 拍卖 竞拍中</span><span>￥1888</span></a></li></ul>'
    )
    items = server.parse_anchors("zhuanzhuan", html)
    for it in items:
        print("      ", it["itemId"], "|", it["price"], "|", it["title"])
    assert len(items) == 2, "H5 解析条数不对：%d" % len(items)
    assert sorted(i["price"] for i in items) == [1888.0, 2380.0], "H5 价格抽取失败"
    print("[4/4] H5 兜底解析 OK，共 %d 条" % len(items))


if __name__ == "__main__":
    try:
        t_sign()
        t_mtop()
        t_generic()
        t_html()
        print("\n全部自检通过 [OK]")
    except AssertionError as e:
        print("\n自检失败 [FAIL]", e)
        sys.exit(1)
