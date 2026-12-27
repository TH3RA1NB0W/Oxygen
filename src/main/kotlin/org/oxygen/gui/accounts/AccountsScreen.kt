package org.oxygen.gui.accounts

import androidx.compose.runtime.Composable
import net.minecraft.client.Minecraft
import net.minecraft.client.audio.PositionedSoundRecord
import net.minecraft.client.gui.GuiScreen
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.util.ResourceLocation
import org.lwjgl.input.Keyboard
import org.lwjgl.input.Mouse
import org.oxygen.accounts.Account
import org.oxygen.accounts.AccountExecutor
import org.oxygen.accounts.AccountType
import org.oxygen.accounts.HeadTextures
import org.oxygen.accounts.MicrosoftLogin
import org.oxygen.accounts.types.CrackedAccount
import org.oxygen.accounts.types.MicrosoftAccount
import org.oxygen.accounts.types.SessionAccount
import org.oxygen.accounts.types.TheAlteningAccount
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.text.TextBridge
import org.oxygen.gui.mainmenu.MainMenu
import org.oxygen.managers.AccountManager
import org.oxygen.module.modules.client.Notification
import org.oxygen.gui.components.handleTextKey
import org.oxygen.gui.icons.OxygenIcons
import org.oxygen.graphics.compose.Align
import org.oxygen.graphics.compose.Box
import org.oxygen.graphics.compose.Canvas
import org.oxygen.graphics.compose.ComposeScreen
import org.oxygen.graphics.compose.KeyInput
import org.oxygen.graphics.compose.Modifier
import org.oxygen.graphics.compose.Node
import org.oxygen.graphics.compose.TextFieldState
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.utils.Lang
import org.oxygen.utils.MinecraftWrapper
import org.oxygen.utils.render.RenderUtil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val ACCENT = 0xFF6B8AF6.toInt()
private const val ACCENT_DEEP = 0xFF4F6FE8.toInt()
private const val INK = 0xFF34425F.toInt()
private const val INK2 = 0xFF4C5E86.toInt()
private const val MUTED = 0xFF8A97B3.toInt()
private const val SURFACE = 0xFFEEF3FB.toInt()
private const val PANEL_BG = 0xE6F8FBFF.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
private const val OK_COLOR = 0xFF3A9D7C.toInt()
private const val WARN_COLOR = 0xFFC98A3A.toInt()
private const val ERR_COLOR = 0xFFD4695D.toInt()

private const val PANEL_X = 370f
private const val PANEL_Y = 118f
private const val PANEL_W = 1180f
private const val PANEL_H = 820f
private const val ROW_H = 88f
private const val ROW_GAP = 12f

private fun argb(rgb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
    return (a shl 24) or (rgb and 0xFFFFFF)
}

private fun scaleAlpha(color: Int, factor: Float): Int {
    val a = (((color ushr 24) and 0xFF) * factor.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
    return (a shl 24) or (color and 0xFFFFFF)
}

private fun measure(text: String, size: Int, tracking: Float = 0f, scale: Float): Float =
    if (text.isEmpty()) 0f else TextBridge.measureWidth(text, size, tracking, scale)

private fun fitTextHead(text: String, size: Int, maxWidth: Float, scale: Float): String {
    if (text.isEmpty() || maxWidth <= 0f) return ""
    if (measure(text, size, 0f, scale) <= maxWidth) return text
    val ellipsis = "…"
    val ellipsisW = measure(ellipsis, size, 0f, scale)
    if (ellipsisW >= maxWidth) return ellipsis
    val builder = StringBuilder()
    var width = 0f
    var index = 0
    while (index < text.length) {
        val cp = text.codePointAt(index)
        val glyph = String(Character.toChars(cp))
        val glyphW = measure(glyph, size, 0f, scale)
        if (width + glyphW + ellipsisW > maxWidth) break
        builder.append(glyph)
        width += glyphW
        index += Character.charCount(cp)
    }
    return builder.append(ellipsis).toString()
}

private fun fitTextTail(text: String, size: Int, maxWidth: Float, scale: Float): String {
    if (text.isEmpty() || maxWidth <= 0f) return ""
    if (measure(text, size, 0f, scale) <= maxWidth) return text
    var start = 0
    while (start < text.length && measure(text.substring(start), size, 0f, scale) > maxWidth) {
        start++
    }
    return if (start == 0) text else "…" + text.substring(start + 1)
}

private fun easeOutCubic(t: Float): Float {
    val k = t.coerceIn(0f, 1f)
    val inv = 1f - k
    return 1f - inv * inv * inv
}

/**
 * State/logic holder for the Compose AccountsScreen; the Canvas painter and the screen input
 * handlers both operate on this object (plain fields — async login callbacks already hop back via
 * `mc.addScheduledTask`, mirroring the legacy screen).
 */
class AccountsUiState {

    enum class Mode { LIST, FORM, MICROSOFT_WAIT }

    enum class SortMode(val labelKey: String) {
        ADDED("accounts.sort.added"),
        NAME("accounts.sort.name"),
        TYPE("accounts.sort.type");

        val label: String get() = Lang.tr(labelKey)
        fun next(): SortMode = values()[(ordinal + 1) % values().size]
    }

    data class Hit(val x: Float, val y: Float, val w: Float, val h: Float, val action: () -> Unit) {
        fun contains(px: Float, py: Float): Boolean = px >= x && px <= x + w && py >= y && py <= y + h
    }

    data class MetaPart(val text: String, val color: Int, val icon: String? = null)

    var mode = Mode.LIST
    var sortMode = SortMode.ADDED
    val searchBuffer = TextFieldState("", 64)
    val formBuffer = TextFieldState("", 8192)
    var searchFocused = false
    var formType = AccountType.Cracked
    var formError: String? = null
    var formBusy = false
    var showToken = false
    var fieldFocused = false
    var formGeneration = 0
    var msDeviceCode: MicrosoftLogin.DeviceCode? = null
    var msError: String? = null
    var msGenerating = false
    var msGeneration = 0
    var scroll = 0f
    var scrollTarget = 0f
    var maxScroll = 0f
    var busyAccount: Account<*>? = null
    var loginGeneration = 0
    var confirmDelete: Account<*>? = null
    var confirmUntil = 0L
    var toastText: String? = null
    var toastError = false
    var toastStart = 0L
    var toastUntil = 0L
    var openProgress = 0f
    var nowMs = 0L
    var pointerVX = -1f
    var pointerVY = -1f
    var lastFrameMs = 0L
    var parentScreen: GuiScreen? = null
    val hits = ArrayList<Hit>()

    private val mc: Minecraft get() = Minecraft.getMinecraft()

    /** Called from initGui: loads accounts, prefetches missing cracked names / head textures. */
    fun init() {
        AccountManager.load()
        for (account in AccountManager.getAccounts()) {
            if (account.type == AccountType.Cracked && account.cache.username.isBlank()) {
                account.fetchInfo()
            }
            account.cache.loadHead(account.type != AccountType.Cracked)
        }
        openProgress = 0f
        lastFrameMs = 0L
        mode = Mode.LIST
        searchFocused = false
        fieldFocused = false
        searchBuffer.clear()
        scroll = 0f
        scrollTarget = 0f
        busyAccount = null
        confirmDelete = null
        toastText = null
    }

    /** Per-frame bookkeeping: pointer, dt, open animation, confirm/toast expiry. */
    fun advance(sr: ScaledResolution, mouseX: Int, mouseY: Int) {
        val vx = VirtualCanvas.toVirtualX(mouseX.toFloat(), sr)
        val vy = VirtualCanvas.toVirtualY(mouseY.toFloat(), sr)
        pointerVX = vx
        pointerVY = vy
        val current = System.currentTimeMillis()
        val dt = if (lastFrameMs == 0L) 0.016f else ((current - lastFrameMs).coerceIn(0L, 50L) / 1000f)
        lastFrameMs = current
        nowMs = current
        openProgress = (openProgress + dt / 0.18f).coerceAtMost(1f)
        if (confirmDelete != null && nowMs > confirmUntil) confirmDelete = null
        if (toastText != null && nowMs > toastUntil) toastText = null
        hits.clear()
    }

    fun panelSlide(): Float = (1f - easeOutCubic(openProgress)) * 8f

    fun hovered(x: Float, y: Float, w: Float, h: Float): Boolean =
        pointerVX >= x && pointerVX <= x + w && pointerVY >= y && pointerVY <= y + h

    fun hit(x: Float, y: Float, w: Float, h: Float, action: () -> Unit) {
        hits.add(Hit(x, y, w, h, action))
    }

    /** Consumes a left click at virtual coordinates against the hit areas registered while drawing. */
    fun clickAt(vx: Float, vy: Float): Boolean {
        for (i in hits.indices.reversed()) {
            val hit = hits[i]
            if (hit.contains(vx, vy)) {
                playClick()
                hit.action()
                return true
            }
        }
        return false
    }

    fun playClick() {
        mc.soundHandler.playSound(PositionedSoundRecord.create(ResourceLocation("gui.button.press"), 1.0f))
    }

    fun filteredAccounts(): List<Account<*>> {
        val query = searchBuffer.value.trim()
        val list = AccountManager.getAccounts().filter { account ->
            if (query.isEmpty()) return@filter true
            account.displayName.lowercase().contains(query) ||
                account.type.name.lowercase().contains(query) ||
                account.type.displayName.lowercase().contains(query)
        }
        return when (sortMode) {
            SortMode.ADDED -> list
            SortMode.NAME -> list.sortedBy { it.displayName.lowercase() }
            SortMode.TYPE -> list.sortedBy { it.type.ordinal }
        }
    }

    fun metaParts(account: Account<*>, isCurrent: Boolean, isBusy: Boolean): List<MetaPart> {
        val parts = ArrayList<MetaPart>()
        if (isBusy) {
            parts.add(MetaPart(Lang.tr("accounts.meta.checking"), ACCENT))
            return parts
        }
        if (account.type == AccountType.Cracked) {
            parts.add(MetaPart(Lang.tr("accounts.meta.local_session"), MUTED))
            return parts
        }
        val error = account.lastError
        if (!account.verified && !error.isNullOrBlank()) {
            parts.add(MetaPart(error, ERR_COLOR, OxygenIcons.WARN))
            return parts
        }
        if (account.cache.username.isBlank()) {
            parts.add(MetaPart(Lang.tr("accounts.meta.unverified"), WARN_COLOR))
            return parts
        }
        when (account.type) {
            AccountType.Session -> {
                parts.add(MetaPart(Lang.tr("accounts.meta.session_token"), MUTED))
                if (account.verified) parts.add(MetaPart(Lang.tr("accounts.meta.valid"), OK_COLOR, OxygenIcons.CHECK))
                else parts.add(MetaPart(Lang.tr("accounts.meta.saved"), MUTED))
            }
            AccountType.Microsoft -> {
                parts.add(MetaPart(Lang.tr("accounts.meta.refresh_valid"), MUTED))
                if (account.verified) parts.add(MetaPart(Lang.tr("accounts.meta.ready"), OK_COLOR, OxygenIcons.CHECK))
                else parts.add(MetaPart(Lang.tr("accounts.meta.saved"), MUTED))
            }
            AccountType.TheAltening -> {
                parts.add(MetaPart(Lang.tr("accounts.meta.token_valid"), MUTED))
                if (account.verified) parts.add(MetaPart(Lang.tr("accounts.meta.ready"), OK_COLOR, OxygenIcons.CHECK))
                else parts.add(MetaPart(Lang.tr("accounts.meta.saved"), MUTED))
            }
            else -> {}
        }
        if (error != null && account.verified) {
            parts.add(MetaPart(error, WARN_COLOR, OxygenIcons.WARN))
        }
        return parts
    }

    fun typeColor(type: AccountType): Int = when (type) {
        AccountType.Cracked -> 0xFF7F93B8.toInt()
        AccountType.Microsoft -> 0xFF4F9DF7.toInt()
        AccountType.Session -> 0xFF9B7BF0.toInt()
        AccountType.TheAltening -> 0xFF2FBFA8.toInt()
    }

    fun showToast(text: String, error: Boolean) {
        toastText = text
        toastError = error
        toastStart = System.currentTimeMillis()
        toastUntil = toastStart + 2400L
    }

    fun goBack() {
        when (mode) {
            Mode.LIST -> mc.displayGuiScreen(parentScreen ?: MainMenu())
            Mode.FORM -> cancelForm()
            Mode.MICROSOFT_WAIT -> cancelMicrosoftFlow()
        }
    }

    fun startAdd(type: AccountType) {
        if (type == AccountType.Microsoft) {
            startMicrosoftFlow()
            return
        }
        mode = Mode.FORM
        formType = type
        formBuffer.clear()
        formError = null
        formBusy = false
        showToken = false
        fieldFocused = true
        searchFocused = false
    }

    fun cancelForm() {
        formGeneration++
        formBusy = false
        formError = null
        fieldFocused = false
        mode = Mode.LIST
    }

    fun submitForm() {
        if (formBusy) return
        formError = null
        when (formType) {
            AccountType.Cracked -> {
                val name = formBuffer.value.trim()
                if (!CrackedAccount.USERNAME_REGEX.matches(name)) {
                    formError = Lang.tr("accounts.error.username")
                    return
                }
                val account = CrackedAccount(name)
                if (!account.fetchInfo()) {
                    formError = account.lastError ?: Lang.tr("accounts.error.create_failed")
                    return
                }
                addAccount(account)
            }
            AccountType.Session, AccountType.TheAltening -> {
                val token = formBuffer.value.trim()
                if (token.isBlank()) {
                    formError = Lang.tr(if (formType == AccountType.Session) "accounts.error.need_session_token" else "accounts.error.need_altening_token")
                    return
                }
                val account: Account<*> = if (formType == AccountType.Session) SessionAccount(token) else TheAlteningAccount(token)
                formBusy = true
                val gen = ++formGeneration
                AccountExecutor.execute {
                    val ok = account.fetchInfo()
                    mc.addScheduledTask {
                        if (gen != formGeneration) return@addScheduledTask
                        formBusy = false
                        if (ok) {
                            addAccount(account)
                        } else {
                            formError = account.lastError ?: Lang.tr("accounts.error.verify_failed")
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    private fun addAccount(account: Account<*>) {
        if (AccountManager.exists(account)) {
            formError = Lang.tr("accounts.error.exists")
            formBusy = false
            return
        }
        AccountManager.add(account)
        account.cache.loadHead(account.type != AccountType.Cracked)
        val name = account.displayName
        formBuffer.clear()
        formError = null
        formBusy = false
        fieldFocused = false
        mode = Mode.LIST
        showToast(Lang.tr("accounts.toast.added", name), false)
    }

    fun startMicrosoftFlow() {
        mode = Mode.MICROSOFT_WAIT
        msDeviceCode = null
        msError = null
        msGenerating = true
        val gen = ++msGeneration
        AccountExecutor.execute {
            try {
                val code = MicrosoftLogin.requestDeviceCode()
                mc.addScheduledTask {
                    if (gen != msGeneration) return@addScheduledTask
                    msDeviceCode = code
                    msGenerating = false
                }
                val data = MicrosoftLogin.pollDeviceLogin(code) { gen != msGeneration }
                if (data == null) return@execute
                mc.addScheduledTask {
                    if (gen != msGeneration) return@addScheduledTask
                    finishMicrosoftAdd(data)
                }
            } catch (e: Exception) {
                mc.addScheduledTask {
                    if (gen != msGeneration) return@addScheduledTask
                    msGenerating = false
                    msError = e.message ?: Lang.tr("accounts.ms.failed")
                }
            }
        }
    }

    private fun finishMicrosoftAdd(data: MicrosoftLogin.LoginData) {
        val account = MicrosoftAccount(data.newRefreshToken)
        account.applyData(data)
        if (AccountManager.exists(account)) {
            msError = Lang.tr("accounts.error.exists")
            return
        }
        AccountManager.add(account)
        account.cache.loadHead(true)
        val ok = Account.applySession(data.username, data.uuid, data.mcToken, "mojang")
        if (ok) {
            AccountManager.setCurrent(account)
            showToast(Lang.tr("accounts.toast.added_and_signed_in", account.displayName), false)
            Notification.success(Lang.tr("accounts.notify.title"), Lang.tr("accounts.notify.switched", account.displayName))
        } else {
            showToast(Lang.tr("accounts.toast.added_switch_failed", account.displayName), true)
        }
        msDeviceCode = null
        msError = null
        mode = Mode.LIST
    }

    fun cancelMicrosoftFlow(updateMode: Boolean = true) {
        msGeneration++
        msDeviceCode = null
        msError = null
        msGenerating = false
        if (updateMode) mode = Mode.LIST
    }

    fun startLogin(account: Account<*>) {
        if (busyAccount != null) return
        if (AccountManager.current === account) return
        busyAccount = account
        val gen = ++loginGeneration
        AccountExecutor.execute {
            var ok = false
            var error: String? = null
            try {
                if (account.fetchInfo()) {
                    ok = account.login()
                    if (!ok) error = account.lastError ?: Lang.tr("accounts.toast.login_failed")
                } else {
                    error = account.lastError ?: Lang.tr("accounts.error.verify_failed")
                }
            } catch (e: Exception) {
                error = e.message ?: Lang.tr("accounts.toast.login_failed")
            }
            mc.addScheduledTask {
                if (gen != loginGeneration) return@addScheduledTask
                busyAccount = null
                if (ok) {
                    AccountManager.setCurrent(account)
                    val text = if (MinecraftWrapper.isInWorld) {
                        Lang.tr("accounts.toast.switched_reconnect", account.displayName)
                    } else {
                        Lang.tr("accounts.toast.switched", account.displayName)
                    }
                    showToast(text, false)
                    Notification.success(Lang.tr("accounts.notify.title"), Lang.tr("accounts.notify.switched", account.displayName))
                } else {
                    account.lastError = error ?: Lang.tr("accounts.toast.login_failed")
                    account.verified = false
                    showToast(error ?: Lang.tr("accounts.toast.login_failed"), true)
                    Notification.error(Lang.tr("accounts.notify.title"), error ?: Lang.tr("accounts.toast.login_failed"))
                }
            }
        }
    }

    fun onDeleteClick(account: Account<*>) {
        if (busyAccount != null) return
        if (AccountManager.current === account) {
            confirmDelete = null
            showToast(Lang.tr("accounts.toast.cannot_delete_current"), true)
            return
        }
        if (confirmDelete === account && nowMs <= confirmUntil) {
            confirmDelete = null
            val name = account.displayName
            if (AccountManager.remove(account)) {
                showToast(Lang.tr("accounts.toast.deleted", name), false)
            }
        } else {
            confirmDelete = account
            confirmUntil = nowMs + 3000L
        }
    }

    fun blinkOn(): Boolean = (nowMs % 1000L) < 530L

    /** Keyboard handling for the account list/search/form. */
    fun key(typedChar: Char, keyCode: Int) {
        val shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT)
        val ctrl = Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL)
        when (mode) {
            Mode.LIST -> {
                if (searchFocused) {
                    when (keyCode) {
                        Keyboard.KEY_ESCAPE -> searchFocused = false
                        Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER -> searchFocused = false
                        else -> handleTextKey(searchBuffer, KeyInput(typedChar, keyCode, shift, ctrl)) {
                            scroll = 0f
                            scrollTarget = 0f
                        }
                    }
                    return
                }
                if (keyCode == Keyboard.KEY_ESCAPE) {
                    goBack()
                }
            }
            Mode.FORM -> {
                if (formBusy) {
                    if (keyCode == Keyboard.KEY_ESCAPE) cancelForm()
                    return
                }
                when (keyCode) {
                    Keyboard.KEY_ESCAPE -> cancelForm()
                    Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER -> submitForm()
                    else -> handleTextKey(formBuffer, KeyInput(typedChar, keyCode, shift, ctrl)) {}
                }
            }
            Mode.MICROSOFT_WAIT -> {
                if (keyCode == Keyboard.KEY_ESCAPE) cancelMicrosoftFlow()
            }
        }
    }
}

class AccountsScreen(val parent: GuiScreen? = null, val state: AccountsUiState = AccountsUiState()) :
    ComposeScreen({ AccountsContent(state) }, drawBackdrop = false) {

    override fun initGui() {
        super.initGui()
        state.parentScreen = parent
        Keyboard.enableRepeatEvents(true)
        state.init()
    }

    override fun onGuiClosed() {
        Keyboard.enableRepeatEvents(false)
        state.cancelMicrosoftFlow(updateMode = false)
        state.confirmDelete = null
        super.onGuiClosed()
    }

    override fun drawScreen(mouseX: Int, mouseY: Int, partialTicks: Float) {
        val sr = ScaledResolution(mc)
        RenderUtil.renderImage(MainMenu.Resource.getFlatBackground(), 0, 0, sr.scaledWidth, sr.scaledHeight)
        state.advance(sr, mouseX, mouseY)
        super.drawScreen(mouseX, mouseY, partialTicks)
    }

    override fun mouseClicked(mouseX: Int, mouseY: Int, mouseButton: Int) {
        if (mouseButton == 0) {
            val sr = ScaledResolution(mc)
            val vx = VirtualCanvas.toVirtualX(mouseX.toFloat(), sr)
            val vy = VirtualCanvas.toVirtualY(mouseY.toFloat(), sr)
            if (state.clickAt(vx, vy)) return
            if (state.searchFocused) state.searchFocused = false
            if (state.fieldFocused) state.fieldFocused = false
        }
        super.mouseClicked(mouseX, mouseY, mouseButton)
    }

    override fun handleMouseInput() {
        super.handleMouseInput()
        val wheel = Mouse.getEventDWheel()
        if (wheel != 0 && state.mode == AccountsUiState.Mode.LIST) {
            state.scrollTarget = (state.scrollTarget - wheel / 120f * 72f).coerceIn(0f, state.maxScroll)
        }
    }

    override fun keyTyped(typedChar: Char, keyCode: Int) {
        state.key(typedChar, keyCode)
    }

}

@Composable
fun AccountsContent(state: AccountsUiState) {
    Box(modifier = Modifier.fillMaxSize(), align = Align.TOP_START) {
        Canvas(modifier = Modifier.width(1920f).height(1080f).tag("accounts:canvas")) { canvas: Canvas2D, node: Node ->
            drawAccounts(canvas, node, state)
        }
    }
}

private fun drawIcon(canvas: Canvas2D, baseSize: Int, glyph: String, vcx: Float, vcy: Float, color: Int) {
    if (glyph.isEmpty()) return
    canvas.text(vcx, vcy + baseSize * OxygenIcons.ICON_DY_FACTOR, glyph, baseSize, color, centered = true, font = OxygenIcons.FONT)
}

private fun drawSpinner(canvas: Canvas2D, nowMs: Long, cx: Float, cy: Float, color: Int, radius: Float = 7f) {
    val phase = ((nowMs % 900L) / 900f * 8f).toInt()
    for (i in 0 until 8) {
        val angle = Math.toRadians((i * 45).toDouble())
        val px = cx + (cos(angle) * radius).toFloat()
        val py = cy + (sin(angle) * radius).toFloat()
        val active = (i - phase + 8) % 8
        val alpha = 1f - active / 8f
        canvas.circle(px, py, 2.2f, scaleAlpha(color, alpha))
    }
}

private fun drawHeadTexture(canvas: Canvas2D, mc: Minecraft, tex: ResourceLocation, x: Float, y: Float, size: Float) {
    val texture = mc.textureManager.getTexture(tex)
    val id = texture.glTextureId
    if (id <= 0) return
    canvas.texture(x, y, size, size, size * 0.31f, 0f, 0f, 1f, 1f, id)
}

private fun drawAccounts(canvas: Canvas2D, node: Node, state: AccountsUiState) {
    val scale = node.canvasScale
    val mc = Minecraft.getMinecraft()
    drawTopBar(canvas, scale, state)
    drawPanel(canvas, scale, mc, state)
    drawToast(canvas, scale, state)
}

private fun drawTopBar(canvas: Canvas2D, scale: Float, state: AccountsUiState) {
    val text = "ACCOUNT MANAGER · 1.8.9"
    val tracking = 2.7f
    val textW = measure(text, 17, tracking, scale)
    val pillX = 42f
    val pillY = 36f
    val pillH = 52f
    val pillW = 24f + 9f + 12f + textW + 24f
    canvas.shadow(pillX, pillY, pillW, pillH, 26f, argb(0x122246, 0.10f), 10f, 6f)
    canvas.roundRect(pillX, pillY, pillW, pillH, 26f, PANEL_BG)
    canvas.outline(pillX, pillY, pillW, pillH, 26f, 0xD9FFFFFF.toInt(), 2f)
    val cy = pillY + pillH / 2f
    canvas.circle(pillX + 24f + 4.5f, cy, 4.5f, ACCENT)
    canvas.text(pillX + 24f + 9f + 12f, cy, text, 17, 0xFF657795.toInt(), tracking = tracking)

    val bx = 1920f - 42f - 62f
    val by = 32f
    val hovered = state.hovered(bx, by, 62f, 62f)
    canvas.shadow(bx, by, 62f, 62f, 31f, argb(0x122246, 0.10f + if (hovered) 0.08f else 0f), 10f, 8f)
    canvas.roundRect(bx, by, 62f, 62f, 31f, if (hovered) 0xFFE7EEFF.toInt() else PANEL_BG)
    canvas.outline(bx, by, 62f, 62f, 31f, if (hovered) 0x806B8AF6.toInt() else 0xD9FFFFFF.toInt(), 2f)
    drawIcon(canvas, 38, OxygenIcons.BACK, bx + 31f, by + 31f, if (hovered) ACCENT else 0xFF50628A.toInt())
    state.hit(bx, by, 62f, 62f) { state.goBack() }
}

private fun drawPanel(canvas: Canvas2D, scale: Float, mc: Minecraft, state: AccountsUiState) {
    val slide = state.panelSlide()
    val px = PANEL_X
    val py = PANEL_Y + slide
    val pw = PANEL_W
    val ph = PANEL_H
    canvas.shadow(px, py, pw, ph, 44f, argb(0x2C447A, 0.16f), 30f, 18f)
    canvas.roundRect(px, py, pw, ph, 44f, PANEL_BG)
    canvas.outline(px, py, pw, ph, 44f, 0xD9FFFFFF.toInt(), 3f)

    val contentX = px + 44f
    val contentRight = px + pw - 44f

    canvas.roundRect(contentX, py + 38f, 6f, 40f, 3f, ACCENT)
    canvas.text(contentX + 22f, py + 58f, Lang.tr("accounts.title"), 40, INK, tracking = 1.2f)
    canvas.text(contentX + 22f, py + 102f, "ACCOUNTS", 13, MUTED, tracking = 3.6f)

    drawCurrentChip(canvas, scale, mc, state, contentRight, py + 38f)

    val dividerY = py + 138f
    canvas.horizontalGradient(contentX, dividerY, pw - 88f, 1f, 0f, 0x387B89A8, 0x107B89A8)

    when (state.mode) {
        AccountsUiState.Mode.LIST -> {
            drawToolbar(canvas, scale, state, contentX, contentRight)
            drawList(canvas, scale, mc, state, contentX, contentRight)
            drawAddBar(canvas, scale, state, contentX, contentRight)
        }
        AccountsUiState.Mode.FORM -> drawForm(canvas, scale, state, contentX, contentRight)
        AccountsUiState.Mode.MICROSOFT_WAIT -> drawMicrosoftWait(canvas, scale, state, contentX, contentRight)
    }
}

private fun drawCurrentChip(canvas: Canvas2D, scale: Float, mc: Minecraft, state: AccountsUiState, right: Float, y: Float) {
    val current = AccountManager.current
    val name = current?.displayName ?: mc.session.username
    val currentLabel = Lang.tr("accounts.current")
    val nameW = measure(name, 18, 0f, scale)
    val labelW = measure(currentLabel, 12, 1.2f, scale)
    val textW = max(nameW, labelW)
    val chipW = 10f + 44f + 12f + textW + 18f
    val chipX = right - chipW
    val chipH = 62f
    canvas.roundRect(chipX, y, chipW, chipH, 22f, 0xFFEDF3FF.toInt())
    canvas.outline(chipX, y, chipW, chipH, 22f, 0x386C8AF7, 2f)
    val tex = current?.cache?.getHeadTexture(name) ?: HeadTextures.defaultHead(name)
    drawHeadTexture(canvas, mc, tex, chipX + 10f, y + 9f, 44f)
    canvas.outline(chipX + 10f, y + 9f, 44f, 44f, 14f, 0x1A34425F, 2f)
    canvas.text(chipX + 66f, y + 21f, currentLabel, 12, MUTED, tracking = 1.2f)
    canvas.text(chipX + 66f, y + 42f, fitTextHead(name, 18, textW, scale), 18, INK)
}

private fun drawToolbar(canvas: Canvas2D, scale: Float, state: AccountsUiState, contentX: Float, contentRight: Float) {
    val toolbarY = PANEL_Y + 156f
    val toolbarH = 56f
    val centerY = toolbarY + toolbarH / 2f
    val filtered = state.filteredAccounts()

    val sortLabel = state.sortMode.label
    val sortW = 20f + 24f + 9f + measure(sortLabel, 17, 0f, scale) + 8f + 16f + 20f
    val countText = if (state.searchBuffer.value.isBlank()) {
        Lang.tr("accounts.count", AccountManager.size())
    } else {
        Lang.tr("accounts.count.filtered", filtered.size, AccountManager.size())
    }
    val countW = measure(countText, 16, 0f, scale) + 12f
    val searchX = contentX
    val searchY = toolbarY
    val searchW = (contentRight - contentX) - countW - sortW - 28f

    canvas.roundRect(searchX, searchY, searchW, toolbarH, 28f, SURFACE)
    canvas.outline(
        searchX, searchY, searchW, toolbarH, 28f,
        if (state.searchFocused) 0xB36C8AF6.toInt() else 0x286C8AF7,
        if (state.searchFocused) 3f else 2f
    )
    drawIcon(canvas, 28, OxygenIcons.SEARCH, searchX + 34f, centerY, 0xFF7C8DB0.toInt())

    val textX = searchX + 60f
    val maxTextW = searchW - 88f
    val query = state.searchBuffer.value
    val display = if (query.isEmpty()) Lang.tr("accounts.search.placeholder") else fitTextHead(query, 19, maxTextW, scale)
    val textColor = if (query.isEmpty()) 0xFF8D9AB5.toInt() else INK
    canvas.text(textX, centerY, display, 19, textColor)
    if (state.searchFocused && state.blinkOn()) {
        val caretX = textX + measure(display, 19, 0f, scale) + 2f
        canvas.rect(caretX, centerY - 11f, 2f, 22f, ACCENT)
    }
    state.hit(searchX, searchY, searchW, toolbarH) {
        state.searchFocused = true
        state.fieldFocused = false
    }

    val drawnCountW = measure(countText, 16, 0f, scale)
    canvas.text(contentRight - sortW - 14f - drawnCountW, centerY, countText, 16, MUTED)

    val sortX = contentRight - sortW
    val sortHover = state.hovered(sortX, toolbarY, sortW, toolbarH)
    canvas.roundRect(sortX, toolbarY, sortW, toolbarH, 28f, if (sortHover) 0xFFE7EEFF.toInt() else SURFACE)
    canvas.outline(sortX, toolbarY, sortW, toolbarH, 28f, if (sortHover) 0x806C8AF6.toInt() else 0x286C8AF7, 2f)
    drawIcon(canvas, 24, OxygenIcons.SORT, sortX + 32f, centerY, 0xFF5F79D8.toInt())
    canvas.text(sortX + 50f, centerY, sortLabel, 17, INK2)
    drawIcon(canvas, 18, OxygenIcons.CHEVRON, sortX + sortW - 24f, centerY, 0xFF9AA7C2.toInt())
    state.hit(sortX, toolbarY, sortW, toolbarH) {
        state.sortMode = state.sortMode.next()
        state.scroll = 0f
        state.scrollTarget = 0f
    }
}

private fun drawList(canvas: Canvas2D, scale: Float, mc: Minecraft, state: AccountsUiState, contentX: Float, contentRight: Float) {
    val viewportX = contentX
    val viewportY = PANEL_Y + 230f
    val viewportW = contentRight - contentX
    val viewportH = 484f
    val filtered = state.filteredAccounts()
    val contentH = if (filtered.isEmpty()) 0f else filtered.size * (ROW_H + ROW_GAP) - ROW_GAP
    state.maxScroll = max(0f, contentH - viewportH)
    state.scrollTarget = state.scrollTarget.coerceIn(0f, state.maxScroll)
    state.scroll = state.scroll.coerceIn(0f, state.maxScroll)

    if (filtered.isEmpty()) {
        drawEmptyState(canvas, viewportX, viewportY, viewportW, viewportH, AccountManager.size() > 0)
        return
    }

    canvas.pushScissor(viewportX, viewportY, viewportW, viewportH)
    try {
        for (i in filtered.indices) {
            val rowY = viewportY - state.scroll + i * (ROW_H + ROW_GAP)
            if (rowY + ROW_H < viewportY - 1f) continue
            if (rowY > viewportY + viewportH + 1f) break
            drawAccountRow(canvas, scale, mc, state, filtered[i], viewportX, rowY, viewportW, ROW_H)
        }
    } finally {
        canvas.popScissor()
    }

    if (state.maxScroll > 0.01f) {
        val trackX = contentRight + 8f
        val trackY = viewportY + 4f
        val trackW = 6f
        val trackH = viewportH - 8f
        canvas.roundRect(trackX, trackY, trackW, trackH, 3f, 0x1F7B89A8)
        val thumbH = max(60f, trackH * viewportH / contentH)
        val thumbY = trackY + (trackH - thumbH) * (state.scroll / state.maxScroll)
        canvas.roundRect(trackX, thumbY, trackW, thumbH, 3f, 0x6B6C8AF6)
    }
}

private fun drawEmptyState(canvas: Canvas2D, x: Float, y: Float, w: Float, h: Float, filtered: Boolean) {
    val icon = if (filtered) OxygenIcons.SEARCH else OxygenIcons.ACCOUNT
    val title = Lang.tr(if (filtered) "accounts.empty.no_match" else "accounts.empty.none")
    val hint = Lang.tr(if (filtered) "accounts.empty.no_match_hint" else "accounts.empty.none_hint")
    val cx = x + w / 2f
    val cy = y + h / 2f
    canvas.circle(cx, cy - 78f, 40f, 0xFFE7EEFF.toInt())
    drawIcon(canvas, 46, icon, cx, cy - 78f, 0x806B8AF6.toInt())
    canvas.textCentered(cx, cy - 4f, title, 26, INK)
    canvas.textCentered(cx, cy + 32f, hint, 17, MUTED)
}

private fun drawAccountRow(canvas: Canvas2D, scale: Float, mc: Minecraft, state: AccountsUiState, account: Account<*>, x: Float, y: Float, w: Float, h: Float) {
    val isCurrent = AccountManager.current === account
    val isBusy = state.busyAccount === account
    val anyBusy = state.busyAccount != null
    val rowHover = state.hovered(x, y, w, h)
    val confirming = state.confirmDelete === account && state.nowMs <= state.confirmUntil

    state.hit(x, y, w, h) {
        if (state.mode == AccountsUiState.Mode.LIST && !anyBusy && !isCurrent) state.startLogin(account)
    }

    if (isCurrent) {
        canvas.shadow(x, y, w, h, 26f, argb(0x4864BE, 0.08f), 14f, 12f)
        canvas.horizontalGradient(x, y, w, h, 0f, 0xF2E7EFFF.toInt(), 0xF2F0F5FF.toInt())
        canvas.outline(x, y, w, h, 26f, 0x616C8AF7, 2f)
        canvas.roundRect(x + 1f, y + 22f, 5f, h - 44f, 2.5f, ACCENT)
    } else if (rowHover && !anyBusy) {
        canvas.shadow(x, y, w, h, 26f, argb(0x4864BE, 0.12f), 18f, 16f)
        canvas.roundRect(x, y, w, h, 26f, WHITE)
        canvas.outline(x, y, w, h, 26f, 0x6B6C8AF6, 2f)
    } else {
        canvas.roundRect(x, y, w, h, 26f, 0xA8FFFFFF.toInt())
        canvas.outline(x, y, w, h, 26f, 0xE6FFFFFF.toInt(), 2f)
    }

    val ax = x + 18f
    val ay = y + 17f
    val head = account.cache.getHeadTexture(account.displayName)
    drawHeadTexture(canvas, mc, head, ax, ay, 54f)
    canvas.outline(ax, ay, 54f, 54f, 17f, 0x1A34425F, 2f)

    val textX = ax + 54f + 16f
    val nameColor = if (isCurrent) 0xFF2F4BB8.toInt() else INK
    val currentLabel = Lang.tr("accounts.current")
    val badgeW = if (isCurrent) 41f + measure(currentLabel, 13, 0f, scale) else 0f
    val maxNameW = max(80f, (x + w - 230f) - textX - if (isCurrent) badgeW + 10f else 0f)
    val nameText = fitTextHead(account.displayName, 23, maxNameW, scale)
    val drawnNameW = measure(nameText, 23, 0f, scale)
    canvas.text(textX, y + 33f, nameText, 23, nameColor)
    if (isCurrent) {
        val badgeX = textX + drawnNameW + 10f
        val badgeY = y + 21f
        canvas.roundRect(badgeX, badgeY, badgeW, 24f, 12f, 0xFFDFE9FF.toInt())
        drawIcon(canvas, 16, OxygenIcons.CHECK, badgeX + 18f, badgeY + 12f, 0xFF4A66D8.toInt())
        canvas.text(badgeX + 31f, badgeY + 12f, currentLabel, 13, 0xFF4A66D8.toInt())
    }

    val metaY = y + 58f
    canvas.circle(textX + 4f, metaY, 4f, state.typeColor(account.type))
    val typeLabel = account.type.displayName
    canvas.text(textX + 16f, metaY, typeLabel, 15, 0xFF8996B2.toInt())
    var cursor = textX + 16f + measure(typeLabel, 15, 0f, scale)
    val parts = state.metaParts(account, isCurrent, isBusy)
    for (part in parts) {
        val sepW = measure("·", 15, 0f, scale)
        canvas.text(cursor + 4f, metaY, "·", 15, 0xFFC2CBDD.toInt())
        cursor += 8f + sepW + 4f
        if (part.icon != null) {
            drawIcon(canvas, 16, part.icon, cursor + 8f, metaY, part.color)
            cursor += 18f
        }
        val partText = fitTextHead(part.text, 15, max(40f, (x + w - 240f) - cursor), scale)
        canvas.text(cursor, metaY, partText, 15, part.color)
        cursor += measure(partText, 15, 0f, scale)
    }

    val deleteX = x + w - 20f - 44f
    val actionY = y + 22f
    val deleteHover = state.hovered(deleteX, actionY, 44f, 44f)
    val deleteIconColor = when {
        isCurrent -> 0xFFB8C3D9.toInt()
        deleteHover -> WHITE
        else -> 0xFF7E8DAB.toInt()
    }
    if (confirming) {
        val label = Lang.tr("accounts.confirm_delete")
        val confirmW = 11f + 21f + 6f + measure(label, 15, 0f, scale) + 16f
        val bx = deleteX + 44f - confirmW
        canvas.roundRect(bx, actionY, confirmW, 44f, 22f, 0xFFE57366.toInt())
        drawIcon(canvas, 21, OxygenIcons.TRASH, bx + 11f + 10.5f, actionY + 22f, WHITE)
        canvas.text(bx + 11f + 21f + 6f, actionY + 22f, label, 15, WHITE)
        state.hit(bx, actionY, confirmW, 44f) { state.onDeleteClick(account) }
    } else {
        val dbg = when {
            isCurrent -> 0xFFF3F6FC.toInt()
            deleteHover -> 0xFFE57366.toInt()
            else -> 0xFFEEF3FB.toInt()
        }
        canvas.circle(deleteX + 22f, actionY + 22f, 22f, dbg)
        drawIcon(canvas, 23, OxygenIcons.TRASH, deleteX + 22f, actionY + 22f, deleteIconColor)
        state.hit(deleteX, actionY, 44f, 44f) { state.onDeleteClick(account) }
    }

    val loginText = Lang.tr(if (isCurrent) "accounts.signed_in" else "accounts.sign_in")
    val loginIcon = if (isCurrent) OxygenIcons.CHECK else OxygenIcons.LOGIN
    val loginW = if (isCurrent) {
        18f + 21f + 7f + measure(loginText, 16, 0f, scale) + 18f
    } else {
        15f + 22f + 8f + measure(loginText, 16, 0f, scale) + 20f
    }
    val loginX = deleteX - 10f - loginW
    val loginBg = if (isCurrent) {
        0x246C8AF7
    } else if (anyBusy && !isBusy) {
        0x806B8AF6.toInt()
    } else {
        ACCENT
    }
    if (!isCurrent) {
        canvas.shadow(loginX, actionY, loginW, 44f, 22f, argb(0x506EE8, 0.18f), 12f, 10f)
    }
    canvas.roundRect(loginX, actionY, loginW, 44f, 22f, loginBg)
    val loginFg = if (isCurrent) 0xFF4A66D8.toInt() else WHITE
    if (isBusy) {
        drawSpinner(canvas, state.nowMs, loginX + 26f, actionY + 22f, loginFg)
        canvas.text(loginX + 40f, actionY + 22f, Lang.tr("accounts.checking"), 16, loginFg)
    } else {
        val iconX = if (isCurrent) loginX + 18f + 10.5f else loginX + 15f + 11f
        drawIcon(canvas, if (isCurrent) 21 else 22, loginIcon, iconX, actionY + 22f, loginFg)
        val textX2 = if (isCurrent) loginX + 18f + 21f + 7f else loginX + 15f + 22f + 8f
        canvas.text(textX2, actionY + 22f, loginText, 16, loginFg)
    }
    state.hit(loginX, actionY, loginW, 44f) {
        if (state.mode == AccountsUiState.Mode.LIST && !anyBusy && !isCurrent) state.startLogin(account)
    }
}

private fun drawAddBar(canvas: Canvas2D, scale: Float, state: AccountsUiState, contentX: Float, contentRight: Float) {
    val y = PANEL_Y + PANEL_H - 24f - 64f
    val totalW = contentRight - contentX
    val gap = 14f
    val btnW = (totalW - gap * 3f) / 4f
    val items = arrayOf(
        Triple(AccountType.Cracked, Lang.tr("accounts.add.cracked"), OxygenIcons.PERSON),
        Triple(AccountType.Microsoft, Lang.tr("accounts.add.microsoft"), OxygenIcons.ADD),
        Triple(AccountType.Session, Lang.tr("accounts.add.session"), OxygenIcons.KEY),
        Triple(AccountType.TheAltening, Lang.tr("accounts.add.thealtening"), OxygenIcons.LOCK)
    )
    for (i in items.indices) {
        val (type, label, glyph) = items[i]
        val bx = contentX + i * (btnW + gap)
        val hover = state.hovered(bx, y, btnW, 64f) && state.busyAccount == null
        canvas.roundRect(bx, y, btnW, 64f, 22f, if (hover) ACCENT else 0xEBEEF3FB.toInt())
        canvas.outline(bx, y, btnW, 64f, 22f, if (hover) ACCENT else 0xE6FFFFFF.toInt(), 2f)
        if (hover) {
            canvas.shadow(bx, y, btnW, 64f, 22f, argb(0x506EE8, 0.20f), 16f, 16f)
        }
        val labelW = measure(label, 19, 0f, scale)
        val contentW = 34f + 11f + labelW
        val startX = bx + (btnW - contentW) / 2f
        val cy = y + 32f
        canvas.circle(startX + 17f, cy, 17f, if (hover) 0x38FFFFFF else 0xFFE2EBFF.toInt())
        drawIcon(canvas, 22, glyph, startX + 17f, cy, if (hover) WHITE else 0xFF4F6FE8.toInt())
        canvas.text(startX + 45f, cy, label, 19, if (hover) WHITE else 0xFF3F5077.toInt())
        state.hit(bx, y, btnW, 64f) {
            if (state.busyAccount == null) state.startAdd(type)
        }
    }
}

private fun drawForm(canvas: Canvas2D, scale: Float, state: AccountsUiState, contentX: Float, contentRight: Float) {
    val title = Lang.tr("accounts.form.title", state.formType.displayName)
    canvas.text(contentX, PANEL_Y + 186f, title, 26, INK)

    val fieldX = contentX
    val fieldY = PANEL_Y + 216f
    val fieldW = contentRight - contentX
    val fieldH = 60f

    canvas.roundRect(fieldX, fieldY, fieldW, fieldH, 24f, SURFACE)
    canvas.outline(
        fieldX, fieldY, fieldW, fieldH, 24f,
        when {
            state.formError != null -> 0xB3D4695D.toInt()
            state.fieldFocused -> 0xB36C8AF6.toInt()
            else -> 0x286C8AF7
        },
        if (state.fieldFocused) 3f else 2f
    )
    state.hit(fieldX, fieldY, fieldW, fieldH) {
        if (!state.formBusy) {
            state.fieldFocused = true
            state.searchFocused = false
        }
    }

    val tokenType = state.formType != AccountType.Cracked
    val reserveRight = if (tokenType) 60f else 0f
    val textX = fieldX + 24f
    val maxTextW = fieldW - 48f - reserveRight
    val centerY = fieldY + fieldH / 2f
    val placeholder = when (state.formType) {
        AccountType.Cracked -> Lang.tr("accounts.form.placeholder.cracked")
        AccountType.Session -> Lang.tr("accounts.form.placeholder.session")
        AccountType.TheAltening -> Lang.tr("accounts.form.placeholder.thealtening")
        else -> ""
    }
    val raw = state.formBuffer.value
    val rawDisplay = when {
        raw.isEmpty() -> placeholder
        tokenType && !state.showToken -> "•".repeat(raw.length.coerceAtMost(160))
        else -> raw
    }
    val display = if (raw.isEmpty()) fitTextHead(rawDisplay, 19, maxTextW, scale) else fitTextTail(rawDisplay, 19, maxTextW, scale)
    canvas.text(textX, centerY, display, 19, if (raw.isEmpty()) 0xFF8D9AB5.toInt() else INK)
    if (state.fieldFocused && !state.formBusy && state.blinkOn()) {
        val caretX = textX + measure(display, 19, 0f, scale) + 2f
        canvas.rect(caretX, centerY - 12f, 2f, 24f, ACCENT)
    }

    if (tokenType) {
        val eyeX = fieldX + fieldW - 52f
        val eyeHover = state.hovered(eyeX, fieldY + 8f, 44f, 44f)
        drawIcon(canvas, 24, if (state.showToken) OxygenIcons.EYE else OxygenIcons.EYE_OFF, eyeX + 22f, centerY, if (eyeHover) INK2 else MUTED)
        state.hit(eyeX, fieldY + 8f, 44f, 44f) { state.showToken = !state.showToken }
    }

    val hintY = fieldY + fieldH + 30f
    if (state.formError != null) {
        drawIcon(canvas, 18, OxygenIcons.WARN, fieldX + 10f, hintY, ERR_COLOR)
        canvas.text(fieldX + 26f, hintY, state.formError!!, 16, ERR_COLOR)
    } else {
        val hint = Lang.tr(if (tokenType) "accounts.form.hint.token" else "accounts.form.hint.cracked")
        canvas.text(fieldX + 2f, hintY, hint, 16, MUTED)
    }

    val buttonY = PANEL_Y + PANEL_H - 24f - 56f
    val cancelW = 150f
    val cancelHover = state.hovered(contentX, buttonY, cancelW, 56f)
    canvas.roundRect(contentX, buttonY, cancelW, 56f, 28f, if (cancelHover) 0xFFE7EEFF.toInt() else 0x99FFFFFF.toInt())
    canvas.outline(contentX, buttonY, cancelW, 56f, 28f, if (cancelHover) 0x806C8AF6.toInt() else 0xFFD5DEEE.toInt(), 2f)
    canvas.textCentered(contentX + cancelW / 2f, buttonY + 28f, Lang.tr("accounts.button.cancel"), 18, INK2)
    state.hit(contentX, buttonY, cancelW, 56f) { state.cancelForm() }

    val addX = contentX + cancelW + 14f
    val addW = 190f
    val addBg = if (state.formBusy) 0x806B8AF6.toInt() else ACCENT
    if (!state.formBusy) canvas.shadow(addX, buttonY, addW, 56f, 28f, argb(0x506EE8, 0.20f), 16f, 16f)
    canvas.roundRect(addX, buttonY, addW, 56f, 28f, addBg)
    if (state.formBusy) {
        drawSpinner(canvas, state.nowMs, addX + 42f, buttonY + 28f, WHITE)
        canvas.text(addX + 58f, buttonY + 28f, Lang.tr("accounts.checking"), 18, WHITE)
    } else {
        canvas.textCentered(addX + addW / 2f, buttonY + 28f, Lang.tr("accounts.button.add"), 18, WHITE)
    }
    state.hit(addX, buttonY, addW, 56f) { if (!state.formBusy) state.submitForm() }
}

private fun drawMicrosoftWait(canvas: Canvas2D, scale: Float, state: AccountsUiState, contentX: Float, contentRight: Float) {
    val cx = (contentX + contentRight) / 2f
    canvas.text(contentX, PANEL_Y + 186f, Lang.tr("accounts.ms.title"), 26, INK)

    val error = state.msError
    val code = state.msDeviceCode
    if (error != null) {
        canvas.circle(cx, PANEL_Y + 340f, 38f, 0xFFFDECEA.toInt())
        drawIcon(canvas, 42, OxygenIcons.WARN, cx, PANEL_Y + 340f, ERR_COLOR)
        canvas.textCentered(cx, PANEL_Y + 410f, error, 21, ERR_COLOR)
        canvas.textCentered(cx, PANEL_Y + 444f, Lang.tr("accounts.ms.retry_hint"), 16, MUTED)
    } else if (code == null) {
        drawSpinner(canvas, state.nowMs, cx, PANEL_Y + 380f, ACCENT, 10f)
        canvas.textCentered(cx, PANEL_Y + 430f, Lang.tr("accounts.ms.requesting"), 20, INK2)
    } else {
        canvas.textCentered(cx, PANEL_Y + 300f, Lang.tr("accounts.ms.open_browser"), 19, MUTED)
        canvas.textCentered(cx, PANEL_Y + 336f, "microsoft.com/link", 24, ACCENT_DEEP)
        canvas.textCentered(cx, PANEL_Y + 376f, Lang.tr("accounts.ms.enter_code"), 17, MUTED)

        val codeW = max(360f, measure(code.userCode, 46, 4f, scale) + 80f)
        val codeX = cx - codeW / 2f
        val codeY = PANEL_Y + 404f
        canvas.roundRect(codeX, codeY, codeW, 96f, 26f, SURFACE)
        canvas.outline(codeX, codeY, codeW, 96f, 26f, 0x386C8AF7, 2f)
        canvas.textCentered(cx, codeY + 48f, code.userCode, 46, INK, tracking = 4f)

        val copyLabel = Lang.tr("accounts.button.copy_code")
        val copyW = 16f + 21f + 7f + measure(copyLabel, 16, 0f, scale) + 18f
        val copyX = cx - copyW / 2f
        val copyY = codeY + 116f
        val copyHover = state.hovered(copyX, copyY, copyW, 44f)
        canvas.roundRect(copyX, copyY, copyW, 44f, 22f, if (copyHover) ACCENT_DEEP else ACCENT)
        drawIcon(canvas, 21, OxygenIcons.COPY, copyX + 16f + 10.5f, copyY + 22f, WHITE)
        canvas.text(copyX + 16f + 21f + 7f, copyY + 22f, copyLabel, 16, WHITE)
        state.hit(copyX, copyY, copyW, 44f) {
            GuiScreen.setClipboardString(code.userCode)
            state.showToast(Lang.tr("accounts.ms.copied"), false)
        }

        drawSpinner(canvas, state.nowMs, cx - 78f, codeY + 202f, ACCENT)
        canvas.text(cx - 60f, codeY + 202f, Lang.tr("accounts.ms.waiting"), 17, MUTED)
    }

    val buttonY = PANEL_Y + PANEL_H - 24f - 56f
    val cancelW = 150f
    val cancelHover = state.hovered(contentX, buttonY, cancelW, 56f)
    canvas.roundRect(contentX, buttonY, cancelW, 56f, 28f, if (cancelHover) 0xFFE7EEFF.toInt() else 0x99FFFFFF.toInt())
    canvas.outline(contentX, buttonY, cancelW, 56f, 28f, if (cancelHover) 0x806C8AF6.toInt() else 0xFFD5DEEE.toInt(), 2f)
    canvas.textCentered(contentX + cancelW / 2f, buttonY + 28f, Lang.tr("accounts.button.cancel"), 18, INK2)
    state.hit(contentX, buttonY, cancelW, 56f) { state.cancelMicrosoftFlow() }

    if (error != null) {
        val retryX = contentX + cancelW + 14f
        val retryW = 190f
        val retryHover = state.hovered(retryX, buttonY, retryW, 56f)
        canvas.roundRect(retryX, buttonY, retryW, 56f, 28f, if (retryHover) ACCENT_DEEP else ACCENT)
        canvas.textCentered(retryX + retryW / 2f, buttonY + 28f, Lang.tr("accounts.button.retry"), 18, WHITE)
        state.hit(retryX, buttonY, retryW, 56f) { state.startMicrosoftFlow() }
    }
}

private fun drawToast(canvas: Canvas2D, scale: Float, state: AccountsUiState) {
    val text = state.toastText ?: return
    val total = (state.toastUntil - state.toastStart).coerceAtLeast(1L).toFloat()
    val elapsed = (state.nowMs - state.toastStart).toFloat() / total
    val fadeIn = (elapsed / 0.12f).coerceIn(0f, 1f)
    val fadeOut = ((1f - elapsed) / 0.2f).coerceIn(0f, 1f)
    val alpha = min(fadeIn, fadeOut)
    if (alpha <= 0.01f) return
    val color = if (state.toastError) ERR_COLOR else OK_COLOR
    val textW = measure(text, 17, 0f, scale)
    val pillW = 16f + 18f + 8f + textW + 20f
    val pillH = 42f
    val px = 960f - pillW / 2f
    val py = 972f
    canvas.shadow(px, py, pillW, pillH, 21f, argb(0x2C447A, 0.12f * alpha), 14f, 12f)
    canvas.roundRect(px, py, pillW, pillH, 21f, scaleAlpha(0xFFF8FBFF.toInt(), alpha))
    canvas.outline(px, py, pillW, pillH, 21f, scaleAlpha(color, alpha * 0.5f), 2f)
    drawIcon(canvas, 18, if (state.toastError) OxygenIcons.WARN else OxygenIcons.CHECK, px + 25f, py + 21f, scaleAlpha(color, alpha))
    canvas.text(px + 42f, py + 21f, text, 17, scaleAlpha(INK, alpha))
}
