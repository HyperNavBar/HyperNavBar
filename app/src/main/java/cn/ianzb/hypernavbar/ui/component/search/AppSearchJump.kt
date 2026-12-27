package cn.ianzb.hypernavbar.ui.component.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 二级页面搜索定位交接（进程内单例，与 [AppSearchIndex] 同一模式）。
 *
 * 搜索命中子页面内的配置项时，父页面（`HookOptionsPage`）在调用 `HookSubPage.onOpen()`
 * 打开目标二级页面前，先通过 [request] 登记命中配置键；目标二级页面使用
 * `HookSectionList` 渲染分区时读取并在进入后 [consume]，随后滚动定位并播放灰色闪烁。
 *
 * 使用进程内单例而不是 Intent 参数：主导航内二级页（`NavDisplay`）与独立 Activity 二级页
 * （`BaseSubPageActivity`）都在同一进程内打开，两条路径都能拿到交接键，且不改变
 * `HookSubPage.onOpen: () -> Unit` 的既有签名。
 */
object AppSearchJump {

    /** 一次二级页面定位请求；按实例区分，连续两次命中同一卡片也能重新触发定位与闪烁。 */
    class Request internal constructor(val specKey: String)

    private var pendingState by mutableStateOf<Request?>(null)

    /** 尚未被二级页面消费的定位请求；没有待处理项时为 null。 */
    val pending: Request? get() = pendingState

    /** 登记一次二级页面定位请求（由触发跳转的父页面调用）。 */
    fun request(specKey: String) {
        pendingState = Request(specKey)
    }

    /** 消费请求：仅当仍是同一个请求实例时清空，避免误擦之后新登记的请求。 */
    fun consume(request: Request) {
        if (pendingState === request) pendingState = null
    }

    /** 清空待处理请求（每次开始新的搜索跳转前调用，防止旧键残留到之后的页面）。 */
    fun clear() {
        pendingState = null
    }
}
