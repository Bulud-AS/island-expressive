package jp.bulud.island

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.util.Locale

internal enum class IslandLanguage(val tag: String, val nativeName: String) {
    System("", ""),
    Japanese("ja", "日本語"),
    English("en", "English"),
    Chinese("zh-Hans", "简体中文"),
    Spanish("es", "Español");

    companion object {
        private const val Preference = "app_language"

        fun current(context: Context): IslandLanguage {
            val tag = if (Build.VERSION.SDK_INT >= 33) {
                context.getSystemService(LocaleManager::class.java).applicationLocales[0]?.toLanguageTag()
            } else {
                context.getSharedPreferences("island", Context.MODE_PRIVATE).getString(Preference, null)
            }
            if (tag.isNullOrEmpty()) return System
            return entries.firstOrNull { it.tag == tag }
                ?: entries.firstOrNull { it.tag.substringBefore('-') == tag.substringBefore('-') }
                ?: System
        }

        fun select(activity: MainActivity, language: IslandLanguage) {
            if (current(activity) == language) return
            if (Build.VERSION.SDK_INT >= 33) {
                activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language.tag)
                FontStylePreferences.refreshLanguage(activity)
                IslandService.current?.onLanguageChanged()
            } else {
                activity.getSharedPreferences("island", Context.MODE_PRIVATE).edit()
                    .putString(Preference, language.tag).apply()
                FontStylePreferences.refreshLanguage(activity)
                IslandService.current?.onLanguageChanged()
                activity.recreate()
            }
        }

        fun localizedContext(context: Context): Context {
            val tag = current(context).tag
            if (tag.isEmpty()) return context
            val locale = Locale.forLanguageTag(tag)
            val currentLocale = context.resources.configuration.locales[0]
            if (currentLocale != null && currentLocale.toLanguageTag().equals(locale.toLanguageTag(), ignoreCase = true)) {
                return context
            }
            val configuration = Configuration(context.resources.configuration)
            configuration.setLocales(LocaleList(locale))
            return context.createConfigurationContext(configuration)
        }

        fun text(context: Context, id: Int, vararg args: Any): String {
            val resources = localizedContext(context).resources
            return if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args)
        }
    }
}

@Composable
internal fun LanguageSettings(
    language: IslandLanguage,
    onLanguageSelected: (IslandLanguage) -> Unit,
) {
    if (LocalSimple.current) {
        SimpleOptions(IslandLanguage.entries, language, onLanguageSelected) {
            if (it == IslandLanguage.System) stringResource(R.string.follow_device) else it.nativeName
        }
        return
    }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        IslandLanguage.entries.forEachIndexed { index, option ->
            val selected = option == language
            SegmentedSurface(index, IslandLanguage.entries.size) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .selectable(selected, role = Role.RadioButton) { onLanguageSelected(option) }
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected, onClick = null)
                    Text(if (option == IslandLanguage.System) stringResource(R.string.follow_device) else option.nativeName)
                }
            }
        }
    }
}
