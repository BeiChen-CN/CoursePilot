package app.coursepilot.android.ui

enum class AppPage(val title: String) {
    Home("首页"),
    Courses("课程"),
    CourseDetail("课程详情"),
    Attendance("签到"),
    Confirm("确认签到"),
    Tasks("任务"),
    Messages("消息"),
    Reading("阅读"),
    Me("我的"),
    Accounts("账号"),
    Appearance("外观"),
    Permissions("权限与后台"),
    Notifications("通知"),
    Automation("自动化"),
    Diagnostic("诊断"),
    Backup("备份与恢复"),
    Update("检查更新"),
    About("关于"),
    ;

    companion object {
        val tabs = listOf(Home, Courses, Attendance, Tasks, Me)
        val fabPages = setOf(Home)
    }
}
