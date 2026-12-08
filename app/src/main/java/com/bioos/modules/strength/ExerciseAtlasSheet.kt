@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.bioos.modules.strength

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import com.bioos.data.atlas.ExerciseAtlasRepository
import com.bioos.data.atlas.ExerciseAtlasViewModel
import com.bioos.domain.strength.Exercise
import com.bioos.domain.strength.ExerciseCatalog
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.MuscleGroup
import com.bioos.sensors.VoiceCueHelper
import kotlinx.coroutines.delay

private tailrec fun Context.findActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Atlas ćwiczeń po STAŁYCH ID z katalogu (domain/strength): opis, mięśnie, kroki i 3 wskazówki techniki pochodzą z katalogu,
 * zdjęcia z free-exercise-db dopasowane po nazwach zapisanych w katalogu. Całe ładowanie siedzi w [ExerciseAtlasViewModel].
 */
@Composable
fun ExerciseAtlasCard(
    current: ExerciseRef,
    onSelectExercise: (ExerciseRef) -> Unit,
    onCloseAtlas: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val viewModel = remember(activity) {
        ViewModelProvider(
            checkNotNull(activity) { "Atlas wymaga ComponentActivity" },
            ExerciseAtlasViewModel.Factory(ExerciseAtlasRepository.get(context))
        )[ExerciseAtlasViewModel::class.java]
    }
    val ui by viewModel.state.collectAsState()
    val voiceCue = remember { VoiceCueHelper(context) }
    DisposableEffect(Unit) { onDispose { voiceCue.shutdown() } }

    LaunchedEffect(current.key, ui.db.size) { viewModel.show(current) }

    val selected = ui.selected ?: current
    val exercise: Exercise? = selected.exercise
    var searchQuery by remember { mutableStateOf("") }
    var groupFilter by remember { mutableStateOf<MuscleGroup?>(exercise?.group) }
    var animatePhotos by remember { mutableStateOf(true) }
    var activePhotoIdx by remember { mutableIntStateOf(0) }

    LaunchedEffect(ui.bitmaps.size, animatePhotos) {
        activePhotoIdx = 0
        if (ui.bitmaps.size >= 2 && animatePhotos) {
            while (true) {
                delay(1200L)
                activePhotoIdx = (activePhotoIdx + 1) % ui.bitmaps.size
            }
        }
    }

    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF161F2C)), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onCloseAtlas, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Wróć do treningu")
                }
                if (exercise != null) {
                    IconButton(onClick = {
                        voiceCue.testSpeakNow("${exercise.namePl}. ${exercise.steps.joinToString(" ")} ${exercise.cues.joinToString(" ")}")
                    }) { Icon(Icons.Default.VolumeUp, contentDescription = "Przeczytaj na głos", tint = Color(0xFF4ADE80)) }
                }
            }

            Text("Katalog ćwiczeń (po grupie mięśniowej):", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = groupFilter == null, onClick = { groupFilter = null }, label = { Text("Wszystkie") })
                MuscleGroup.entries.forEach { g ->
                    FilterChip(selected = groupFilter == g, onClick = { groupFilter = g }, label = { Text(g.label) })
                }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ExerciseCatalog.all.filter { groupFilter == null || it.group == groupFilter }.forEach { ex ->
                    FilterChip(
                        selected = selected.id == ex.id,
                        onClick = { onSelectExercise(ExerciseRef.of(ex)) },
                        label = { Text(ex.namePl) }
                    )
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it; viewModel.search(it) },
                label = { Text("Szukaj w pełnej bazie 870+ ćwiczeń (np. Dumbbell, Row, Glute, Curl)") },
                modifier = Modifier.fillMaxWidth()
            )
            if (ui.searchResults.isNotEmpty()) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ui.searchResults.forEach { dbItem ->
                        AssistChip(
                            onClick = {
                                viewModel.showDbEntry(dbItem)
                                onSelectExercise(ExerciseRef(null, dbItem.name))
                                searchQuery = ""
                            },
                            label = { Text("${dbItem.name} (${dbItem.primaryMuscles})") }
                        )
                    }
                }
            }

            Text(selected.name, style = MaterialTheme.typography.titleMedium, color = Color(0xFF4ADE80))
            if (exercise != null) {
                Text(
                    "${exercise.group.label} • ${exercise.type.label} • powtórzenia ${exercise.repRange} • przerwa ${exercise.restSeconds.first}–${exercise.restSeconds.last} s • sprzęt: ${exercise.tier.label}",
                    style = MaterialTheme.typography.labelSmall, color = Color.Gray
                )
                Text("Zaangażowane mięśnie: ${exercise.musclesText}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF60A5FA))
            }
            ui.matched?.let { Text("Baza Free-Exercise-DB: ${it.name} • Sprzęt: ${it.equipment}", style = MaterialTheme.typography.labelSmall, color = Color.Gray) }
            ui.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFACC15)) }

            if (ui.loadingDb || ui.loadingImages) {
                Box(Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF0D1117)), contentAlignment = Alignment.Center) {
                    Text("Pobieram zdjęcia instruktażowe z Atlasu...", color = Color.Gray)
                }
            } else if (ui.bitmaps.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (animatePhotos) "Ruch: faza ${activePhotoIdx + 1} z ${ui.bitmaps.size}" else "Faza 1 i faza 2 obok siebie",
                        style = MaterialTheme.typography.labelSmall, color = Color(0xFFFACC15)
                    )
                    FilterChip(selected = animatePhotos, onClick = { animatePhotos = !animatePhotos }, label = { Text(if (animatePhotos) "Animacja: WŁ" else "Pokaż obok siebie") })
                }
                if (animatePhotos || ui.bitmaps.size == 1) {
                    Image(
                        bitmap = ui.bitmaps[activePhotoIdx.coerceIn(0, ui.bitmaps.size - 1)].asImageBitmap(),
                        contentDescription = selected.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black)
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        ui.bitmaps.take(2).forEachIndexed { idx, bmp ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Image(
                                    bitmap = bmp.asImageBitmap(), contentDescription = "Faza ${idx + 1}", contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().height(175.dp).clip(RoundedCornerShape(10.dp))
                                )
                                Text(if (idx == 0) "1. Start" else "2. Koniec", style = MaterialTheme.typography.labelSmall, color = Color(0xFF4ADE80))
                            }
                        }
                    }
                }
            }

            Text("Jak wykonać krok po kroku:", style = MaterialTheme.typography.titleSmall)
            if (exercise != null) {
                exercise.steps.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("3 wskazówki techniki:", style = MaterialTheme.typography.labelMedium, color = Color(0xFF4ADE80))
                        exercise.cues.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = Color(0xFF4ADE80)) }
                    }
                }
                Text(
                    "Ból, uraz lub choroba: skonsultuj się z lekarzem lub fizjoterapeutą. Opisy techniki nie są poradą medyczną.",
                    style = MaterialTheme.typography.labelSmall, color = Color.Gray
                )
            } else {
                // Ćwiczenie własne lub z wyszukiwarki bazy: opis po angielsku z bazy (jeśli jest), bez zgadywania polskiego.
                val en = ui.matched?.instructionsEn.orEmpty().take(4)
                if (en.isEmpty()) Text("Brak opisu dla ćwiczenia własnego.", style = MaterialTheme.typography.bodySmall)
                en.forEachIndexed { i, s -> Text("${i + 1}. $s", style = MaterialTheme.typography.bodySmall) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val q = Uri.encode(exercise?.videoQuery ?: "${selected.name} technika")
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$q")))
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PlayCircle, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Wideo (YT)")
                }
                Button(onClick = { onSelectExercise(selected); onCloseAtlas() }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Ćwicz to teraz")
                }
            }
        }
    }
}
