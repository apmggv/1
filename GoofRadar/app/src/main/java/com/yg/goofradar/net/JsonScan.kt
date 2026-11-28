package com.yg.goofradar.net

import org.json.JSONArray
import org.json.JSONObject

/**
 * 平台 JSON 结构年年变，这里不写死路径：
 * 深度遍历整棵 JSON 树，把所有对象捞出来，交给 ItemMapper 按字段别名打分匹配。
 * 比“写死 resultList[].data.item.main”抗改版得多。
 */
object JsonScan {

    fun objects(root: Any?, max: Int = 2500): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        walk(root, out, max, 0)
        return out
    }

    private fun walk(node: Any?, out: MutableList<JSONObject>, max: Int, depth: Int) {
        if (node == null || depth > 14 || out.size >= max) return
        when (node) {
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    if (out.size >= max) return
                    walk(node.opt(keys.next()), out, max, depth + 1)
                }
                // 后序：先收叶子，保证商品对象排在容器对象前面
                out.add(node)
            }

            is JSONArray -> {
                val n = minOf(node.length(), 300)
                for (i in 0 until n) {
                    if (out.size >= max) return
                    walk(node.opt(i), out, max, depth + 1)
                }
            }
        }
    }
}
