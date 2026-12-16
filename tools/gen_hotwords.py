"""生成语音识别热词表（contextual biasing）。

sherpa-onnx 的中文 char 模型要求热词按字符用空格分隔，每行「字 字 字 分数」。
指令词给高分，歌手/歌名给较低分，避免误触发。
"""
import os
import re

LAB = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(LAB, "app", "src", "main", "assets", "sherpa-cn-14m", "hotwords.txt")

COMMANDS = [
    "播放", "来一首", "来首", "我想听", "我要听", "换一首", "下一首", "上一首",
    "暂停", "继续", "停止", "停止播放", "继续播放", "声音大一点", "声音小一点",
    "随便听听", "推荐", "搜索", "播放下一首", "播放上一首", "退出", "返回",
]

SINGERS = """周杰伦 陈奕迅 邓紫棋 五月天 林俊杰 薛之谦 李荣浩 毛不易 张学友 刘德华
王菲 那英 孙燕姿 张杰 华晨宇 汪苏泷 许嵩 罗大佑 李宗盛 崔健 朴树 许巍 郑钧 汪峰
赵雷 李健 刀郎 凤凰传奇 筷子兄弟 云朵 谭维维 张靓颖 张碧晨 周深 韩红 邓丽君 费翔
齐秦 王杰 张雨生 黄家驹 Beyond 张国荣 梅艳芳 林忆莲 陈慧娴 周传雄 伍佰 任贤齐
张信哲 苏芮 蔡琴 徐小凤 罗文 许冠杰 谭咏麟 黎明 郭富城 陈百强 叶倩文 张惠妹
莫文蔚 梁静茹 刘若英 田馥甄 徐佳莹 蔡依林 萧敬腾 林宥嘉 方大同 陶喆 王力宏 庾澄庆
张宇 迪克牛仔 动力火车 黄品源 满文军 韩磊 腾格尔 降央卓玛 云飞 乌兰图雅 阿宝 王二妮""".split()

SONGS = """晴天 七里香 稻香 告白气球 青花瓷 东风破 夜曲 一路向北 简单爱 星晴 龙卷风
搁浅 花海 兰亭序 菊花台 千里之外 说好不哭 Mojito 手写的从前 不该 蒲公英的约定
富士山下 十年 爱情转移 K歌之王 浮夸 红玫瑰 白玫瑰 好久不见 稳稳的幸福 因为爱情
你的背包 淘汰 阴天快乐 陀飞轮 沙龙 落花流水 岁月如歌 单车
光年之外 泡沫 喜欢你 倒数 句号 多远都要在一起 来自天堂的魔鬼 画 我的秘密 心跳
倔强 温柔 突然好想你 知足 干杯 恋爱ing 离开地球表面 星空 后来的我们 拥抱
江南 一千年以后 曹操 修炼爱情 可惜没如果 醉赤壁 编号89757 美人鱼
演员 认真的雪 丑八怪 一半 刚刚好 绅士 你还要我怎样 意外
模特 李白 消愁 像我这样的人 平凡之路 牧马城市 如果有一天我变得很有钱
后来 为爱痴狂 很爱很爱你 成全 一次幸福的机会 原来你也在这里
大鱼 起风了 成都 南方姑娘 南山南 斑马斑马 天空之城 贝加尔湖畔 风吹麦浪 传奇
海阔天空 光辉岁月 真的爱你 遥望 灰色轨迹 冷雨夜 大地 不再犹豫
遥远的她 吻别 一千个伤心的理由 忘记你我做不到 慢慢 饿狼传说 李香兰
朋友 水手 星星点灯 大约在冬季 外面的世界 花心 让我欢喜让我忧
童话 寂寞沙洲冷 我的心太乱 黄昏 信仰 爱如潮水 过火 白月光 别怕我伤心
蓝莲花 曾经的你 礼物 时光 旅行 完美生活
最炫民族风 荷塘月色 月亮之上 自由飞翔 全是爱
小苹果 老男孩 父亲 春天里 怒放的生命 飞得更高 北京北京 一起摇摆
天路 天亮了 青藏高原 九儿 好汉歌 滚滚长江东逝水 女儿情 敢问路在何方 一剪梅
甜蜜蜜 月亮代表我的心 恰似你的温柔 我只在乎你 难忘今宵 好日子 辣妹子
心雨 涛声依旧 一帘幽梦 真的好想你 常回家看看 纤夫的爱 九百九十九朵玫瑰
爱上一个不回家的人 伤痕 梦醒时分 一生何求 上海滩 万水千山总是情
铁血丹心 沧海一声笑 男儿当自强 男儿志 世间始终你好
""" .replace("\n", " ").split()

# 去重、去空
def uniq(seq):
    seen, out = set(), []
    for s in seq:
        s = s.strip()
        if s and s not in seen:
            seen.add(s)
            out.append(s)
    return out

COMMANDS = uniq(COMMANDS)
SINGERS = uniq(SINGERS)
SONGS = uniq([s for s in SONGS if len(s) <= 8])


def cjk_only(words):
    """tokens.txt 是纯中文单字表，含英文/数字的热词会被 C++ 直接丢弃并刷警告，这里先剔掉。"""
    return [w for w in words if re.fullmatch(r"[\u4e00-\u9fff]+", w)]


COMMANDS = cjk_only(COMMANDS)
SINGERS = cjk_only(SINGERS)
SONGS = cjk_only(SONGS)

lines = []
for w in COMMANDS:
    lines.append(" ".join(w) + " :2.5")
for w in SINGERS:
    lines.append(" ".join(w) + " :2.5")
for w in SONGS:
    lines.append(" ".join(w) + " :2.5")

os.makedirs(os.path.dirname(OUT), exist_ok=True)
with open(OUT, "w", encoding="utf8") as f:
    f.write("\n".join(lines) + "\n")
print(f"写出 {len(lines)} 条热词 → {OUT}")
print(f"指令 {len(COMMANDS)} / 歌手 {len(SINGERS)} / 歌名 {len(SONGS)}")


