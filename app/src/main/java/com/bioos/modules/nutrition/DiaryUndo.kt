package com.bioos.modules.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity

/** Usunięcie wpisu z dziennika z możliwością cofnięcia: wpis wraca z tym samym id, czasem i wartościami. */
object DiaryUndo {
    /** Czas, przez który widać „Cofnij”. */
    const val WINDOW_MS = 8_000L

    /** Usuwa wpis i zwraca jego kopię do przywrócenia (null = wpisu już nie było). */
    suspend fun delete(dao: BioDao, id: Long): NutritionLogEntity? {
        val removed = dao.getNutritionLog(id)
        dao.deleteNutritionLog(id)
        return removed
    }

    suspend fun restore(dao: BioDao, removed: NutritionLogEntity) {
        dao.insertNutritionLog(removed)
    }
}

/** Pasek „Usunięto wpis: … [Cofnij]”. */
@Composable
fun DeletedLogBar(removed: NutritionLogEntity, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Usunięto wpis: ${removed.mealDescription}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cofnij") }
        }
    }
}
