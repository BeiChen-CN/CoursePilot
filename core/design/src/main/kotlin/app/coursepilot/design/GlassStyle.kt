package app.coursepilot.design


enum class GlassStyle(val label: String, val description: String) {
    Liquid("液体玻璃", "折射并提亮背后的内容"),
    Blur("模糊", "只模糊背景，不改变颜色"),
    Off("关闭", "纯色底栏，最省电"),
}
