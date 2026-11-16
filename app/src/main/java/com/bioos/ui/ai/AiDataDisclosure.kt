package com.bioos.ui.ai

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bioos.core.ai.AiDataCatalog
import com.bioos.core.config.AiProvider
import com.bioos.core.config.UserProfileConfig

/**
 * Ekran „Jakie dane idą do AI”: co wysyłamy i kiedy, czego nie wysyłamy, gdzie leżą klucze i że zasady przetwarzania zależą od dostawcy.
 * Treść pochodzi z [AiDataCatalog] (sprawdzanego testem względem prawdziwego payloadu).
 */
@Composable
fun AiDataDisclosure(config: UserProfileConfig, hasPrimaryKey: Boolean, hasBackupGroqKey: Boolean, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Jakie dane idą do AI", style = MaterialTheme.typography.titleMedium)

            val model = config.activeModelName().ifBlank { "nie wybrano modelu" }
            Text(
                "Aktywny dostawca: ${config.aiProvider.displayName} • model: $model • klucz: ${if (hasPrimaryKey) "wpisany" else "brak"}" +
                    " • zapasowy Groq: ${if (hasBackupGroqKey) "tak" else "nie"}",
                style = MaterialTheme.typography.bodySmall, color = Color.Gray
            )
            if (!hasPrimaryKey && !hasBackupGroqKey) Text(AiDataCatalog.OFFLINE_NOTE, style = MaterialTheme.typography.bodySmall, color = Color(0xFF4ADE80))
            if (hasBackupGroqKey && config.aiProvider != AiProvider.GROQ) Text(AiDataCatalog.BACKUP_NOTE, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFACC15))

            HorizontalDivider()
            Text("Co wysyła aplikacja i kiedy", style = MaterialTheme.typography.titleSmall)
            AiDataCatalog.FEATURES.forEach { f ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(f.title, style = MaterialTheme.typography.labelLarge)
                    Text("Kiedy: ${f.trigger}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    f.sent.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
            }

            HorizontalDivider()
            Text("Pola JSON dla trenera AI (podgląd w zakładce Trener AI)", style = MaterialTheme.typography.titleSmall)
            AiDataCatalog.TRAINER_PAYLOAD_FIELDS.forEach { (group, fields) ->
                Text("• $group: ${fields.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
            }

            HorizontalDivider()
            Text("Czego NIE wysyłamy", style = MaterialTheme.typography.titleSmall)
            AiDataCatalog.NEVER_SENT.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }

            HorizontalDivider()
            Text("Klucze API", style = MaterialTheme.typography.titleSmall)
            Text(AiDataCatalog.KEYS_LOCAL, style = MaterialTheme.typography.bodySmall)

            HorizontalDivider()
            Text("Zasady dostawcy", style = MaterialTheme.typography.titleSmall)
            Text(AiDataCatalog.PROVIDER_TERMS, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFACC15))
        }
    }
}
