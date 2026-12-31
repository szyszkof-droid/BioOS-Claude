package com.bioos.ui.newui

import com.bioos.ui.rememberLoadedState
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.bioos.data.atlas.CustomExercisePhotos
import com.bioos.data.atlas.MovementPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ExercisePhotoUi internal constructor(
    val image: Bitmap?, val busy: Boolean, val error: Boolean, val choose: () -> Unit, val remove: () -> Unit
)

@Composable
internal fun rememberExercisePhoto(exerciseKey: String?, phase: MovementPhase): ExercisePhotoUi? {
    val context = LocalContext.current.applicationContext
    val store = remember(context, phase) { CustomExercisePhotos(context, phase) }
    var destination by rememberSaveable { mutableStateOf<String?>(null) }
    var pickedUri by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf(false) }
    var errorKey by rememberSaveable { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) destination = null
        pickedUri = uri?.toString()
    }
    LaunchedEffect(destination, pickedUri, removing) {
        val key = destination ?: return@LaunchedEffect
        val uri = pickedUri
        if (!removing && uri == null) return@LaunchedEffect
        try {
            withContext(Dispatchers.IO) {
                if (uri != null) store.save(key, Uri.parse(uri)) else store.remove(key)
            }
            revision++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorKey = key
        }
        destination = null
        pickedUri = null
        removing = false
    }
    if (exerciseKey == null) return null
    val image = key(exerciseKey) {
        rememberLoadedState<Bitmap?>(null, exerciseKey, revision) {
            withContext(Dispatchers.IO) { store.read(exerciseKey) }
        }.value
    }
    return ExercisePhotoUi(image, destination != null, errorKey == exerciseKey,
        choose = {
            errorKey = null
            destination = exerciseKey
            picker.launch(arrayOf("image/*"))
        },
        remove = {
            errorKey = null
            destination = exerciseKey
            removing = true
        }
    )
}
