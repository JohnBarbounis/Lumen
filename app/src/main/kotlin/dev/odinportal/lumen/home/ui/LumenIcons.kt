package dev.odinportal.lumen.home.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import dev.odinportal.lumen.home.R

/**
 * Lumen's icons: Google's Material Symbols Rounded (Apache 2.0; `res/drawable/ic_sym_*`), one family for the section
 * cards, the menu and game options.
 */
enum class LumenIcon(@DrawableRes val res: Int) {
    CAPTURES(R.drawable.ic_sym_photo_library),
    TV(R.drawable.ic_sym_tv),
    AIRPLANE(R.drawable.ic_sym_flight),
    TIMER(R.drawable.ic_sym_timer),
    VIBRATION(R.drawable.ic_sym_vibration),
    ACTIVITY(R.drawable.ic_sym_monitoring),
    ACHIEVEMENTS(R.drawable.ic_sym_trophy),
    SURPRISE(R.drawable.ic_sym_casino),
    NEWS(R.drawable.ic_sym_newspaper),
    STORE(R.drawable.ic_sym_local_mall),
    COLLECTION(R.drawable.ic_sym_grid_view),
    SORT(R.drawable.ic_sym_sort),
    THEME(R.drawable.ic_sym_palette),
    SETTINGS(R.drawable.ic_sym_settings),
    BATTERY(R.drawable.ic_sym_battery_full),
    SOUND(R.drawable.ic_sym_volume_up),
    MUTED(R.drawable.ic_sym_volume_off),
    REFRESH(R.drawable.ic_sym_sync),
    SEARCH(R.drawable.ic_sym_search),
    UPDATE(R.drawable.ic_sym_system_update),
    CLOSE(R.drawable.ic_sym_close),
    DELETE(R.drawable.ic_sym_delete),
    POWER(R.drawable.ic_sym_power),
    SLEEP(R.drawable.ic_sym_bedtime),
    RESTART(R.drawable.ic_sym_restart),
    EDIT(R.drawable.ic_sym_edit),
    PLAY(R.drawable.ic_sym_play_arrow),
    INSTALL(R.drawable.ic_sym_download),
    FAVOURITE(R.drawable.ic_sym_favorite),
    FAVOURITE_ON(R.drawable.ic_sym_favorite_fill),
    HIDDEN(R.drawable.ic_sym_visibility_off),
    PERSON(R.drawable.ic_sym_person),
    ACCOUNT(R.drawable.ic_sym_account_circle),
    PERFORMANCE(R.drawable.ic_sym_speed),
    EMULATION(R.drawable.ic_sym_sports_esports),
    DOWNLOADING(R.drawable.ic_sym_downloading),
    FOLDER(R.drawable.ic_sym_folder_open),
    APPS(R.drawable.ic_sym_apps),
    HISTORY(R.drawable.ic_sym_history),
    HOME(R.drawable.ic_sym_home),
    NOTIFICATIONS(R.drawable.ic_sym_notifications),
    BUILD(R.drawable.ic_sym_build),
    START_UP(R.drawable.ic_sym_rocket_launch),
    BRIGHTNESS(R.drawable.ic_sym_light_mode),
    ERROR(R.drawable.ic_sym_error),
    ACCESSIBILITY(R.drawable.ic_sym_accessibility),
    INFO(R.drawable.ic_sym_info),
    DONE(R.drawable.ic_sym_check_circle),
    SCREENSHOT(R.drawable.ic_sym_screenshot),
    DO_NOT_DISTURB(R.drawable.ic_sym_do_not_disturb),
    WIFI(R.drawable.ic_sym_wifi),
    WIFI_OFF(R.drawable.ic_sym_wifi_off),
    BLUETOOTH(R.drawable.ic_sym_bluetooth),
    SWITCH_USER(R.drawable.ic_sym_swap_horiz),
    LOG_OUT(R.drawable.ic_sym_logout),
}

/** [icon] tinted [color], filling [modifier]'s size (the symbol keeps Material's own padding inside its square). */
@Composable
fun LumenIconImage(icon: LumenIcon, color: Color, modifier: Modifier = Modifier) {
    Image(painterResource(icon.res), contentDescription = null, modifier = modifier, colorFilter = ColorFilter.tint(color))
}
