package app.aaps.ui.compose.overview.home

import androidx.lifecycle.ViewModel
import app.aaps.core.interfaces.ui.AppIcon
import app.aaps.core.interfaces.ui.AppIconSwitcher
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
@ViewModelKey
@Inject
class AppIconViewModel(private val switcher: AppIconSwitcher) : ViewModel() {

    private val _icon = MutableStateFlow(switcher.current())
    val icon: StateFlow<AppIcon> = _icon.asStateFlow()

    fun choose(icon: AppIcon) {
        switcher.choose(icon)
        _icon.value = icon
    }
}
