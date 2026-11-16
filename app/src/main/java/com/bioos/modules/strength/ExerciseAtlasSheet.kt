package com.bioos.modules.strength

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
import com.bioos.sensors.VoiceCueHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ExerciseGuideInfo(
    val title: String,
    val englishDbKeywords: List<String>,
    val targetMuscles: String,
    val steps: List<String>,
    val kneeAndHeartSafety: String,
    val videoSearchQuery: String
)

data class FreeDbExerciseEntry(
    val id: String,
    val name: String,
    val primaryMuscles: String,
    val equipment: String,
    val imagePaths: List<String>,
    val instructionsEn: List<String>
)

object ExerciseAtlasRepository {
    private const val DB_JSON_URL = "https://raw.githubusercontent.com/yuhonas/free-exercise-db/main/dist/exercises.json"
    private const val IMG_BASE_URL = "https://raw.githubusercontent.com/yuhonas/free-exercise-db/main/exercises/"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedDbList: List<FreeDbExerciseEntry>? = null

    suspend fun loadFreeExerciseDatabase(context: Context): List<FreeDbExerciseEntry> = withContext(Dispatchers.IO) {
        cachedDbList?.let { if (it.isNotEmpty()) return@withContext it }

        val cacheFile = File(context.filesDir, "free_exercise_db_v1.json")
        val jsonText = if (cacheFile.exists() && cacheFile.length() > 10_000L) {
            runCatching { cacheFile.readText() }.getOrNull()
        } else {
            runCatching {
                val req = Request.Builder().url(DB_JSON_URL).build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                }
            }.getOrNull()?.also { downloaded ->
                runCatching { cacheFile.writeText(downloaded) }
            }
        } ?: return@withContext emptyList()

        val parsed = runCatching {
            val arr = JSONArray(jsonText)
            val list = ArrayList<FreeDbExerciseEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val imgs = mutableListOf<String>()
                o.optJSONArray("images")?.let { ia ->
                    for (j in 0 until ia.length()) imgs.add(ia.optString(j))
                }
                val inst = mutableListOf<String>()
                o.optJSONArray("instructions")?.let { ina ->
                    for (j in 0 until ina.length()) inst.add(ina.optString(j))
                }
                val muscles = mutableListOf<String>()
                o.optJSONArray("primaryMuscles")?.let { ma ->
                    for (j in 0 until ma.length()) muscles.add(ma.optString(j))
                }
                list.add(
                    FreeDbExerciseEntry(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        primaryMuscles = muscles.joinToString(", "),
                        equipment = o.optString("equipment", ""),
                        imagePaths = imgs,
                        instructionsEn = inst
                    )
                )
            }
            list
        }.getOrDefault(emptyList())

        cachedDbList = parsed
        return@withContext parsed
    }

    suspend fun loadExerciseBitmaps(context: Context, imagePaths: List<String>): List<Bitmap> = withContext(Dispatchers.IO) {
        val out = mutableListOf<Bitmap>()
        val imgCacheDir = File(context.cacheDir, "atlas_imgs").apply { mkdirs() }

        for (relPath in imagePaths.take(2)) {
            val safeFileName = relPath.replace("/", "_")
            val localFile = File(imgCacheDir, safeFileName)

            if (!localFile.exists() || localFile.length() < 500L) {
                runCatching {
                    val req = Request.Builder().url(IMG_BASE_URL + relPath).build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val bytes = resp.body?.bytes()
                            if (bytes != null && bytes.isNotEmpty()) {
                                localFile.writeBytes(bytes)
                            }
                        }
                    }
                }
            }

            if (localFile.exists() && localFile.length() > 500L) {
                runCatching { BitmapFactory.decodeFile(localFile.absolutePath) }.getOrNull()?.let { bmp ->
                    out.add(bmp)
                }
            }
        }
        return@withContext out
    }

    fun findBestDbMatch(polishOrCustomName: String, db: List<FreeDbExerciseEntry>, keywords: List<String>): FreeDbExerciseEntry? {
        if (db.isEmpty()) return null
        val clean = polishOrCustomName.lowercase(Locale.US)

        // 1. Szukaj po slowach kluczowych z mapowania polskiego
        for (kw in keywords) {
            val kwLower = kw.lowercase(Locale.US)
            db.firstOrNull { it.name.equals(kwLower, ignoreCase = true) || it.id.equals(kwLower, ignoreCase = true) }?.let { return it }
            db.firstOrNull { kwLower in it.name.lowercase(Locale.US) }?.let { return it }
        }

        // 2. Szukaj bezposrednio po nazwie (jesli uzytkownik wybral angielska nazwe z wyszukiwarki Atlasu)
        db.firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { return it }
        return db.firstOrNull { clean in it.name.lowercase(Locale.US) }
    }

    fun getGuideForExercise(name: String): ExerciseGuideInfo {
        val l = name.lowercase(Locale("pl", "PL"))
        return when {
            "rdl" in l || "martwy ciąg" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Romanian Deadlift", "Stiff-Legged Barbell Deadlift", "Romanian Deadlift With Dumbbells"),
                targetMuscles = "Mięśnie dwugłowe uda (tył uda), pośladkowe wielkie, prostowniki grzbietu",
                steps = listOf(
                    "1. Stań na szerokość bioder, sztangę lub hantle trzymaj blisko ud.",
                    "2. Odblokuj lekko kolana (kąt ~160°) i ZAMROŹ ten kąt — nie rób przysiadu!",
                    "3. Wypchnij biodra mocno w tył (jakbyś chciał zamknąć drzwi pośladkami), prowadząc ciężar po udach do połowy piszczeli.",
                    "4. Gdy poczujesz rozciąganie z tyłu ud, zepnij pośladki i wróć do pionu wraz z wydechem."
                ),
                kneeAndHeartSafety = "OCHRONA KOLAN I SERCA: Kolana są nieruchome, cały ruch idzie ze stawu biodrowego (0% przeciążenia rzepki). Nie wstrzymuj powietrza na dole.",
                videoSearchQuery = "Martwy ciąg rumuński RDL prawidłowa technika"
            )
            "hip thrust" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Barbell Glute Bridge", "Barbell Hip Thrust"),
                targetMuscles = "Mięśnie pośladkowe wielkie, dwugłowe uda (bez obciążania kręgosłupa i kolan)",
                steps = listOf(
                    "1. Oprzyj górną część pleców (pod łopatkami) o brzeg ławki, sztangę/hantle połóż na biodrach.",
                    "2. Ustaw stopy tak, aby w górnej fazie ruchu w kolanie był kąt prosty (90°).",
                    "3. Z wydechem wypchnij biodra w górę, aż tułów będzie równoległy do podłogi.",
                    "4. Przytrzymaj 1 sekundę spięte pośladki na górze (broda przyciągnięta do mostka)."
                ),
                kneeAndHeartSafety = "OCHRONA KOLAN: Najbezpieczniejsze ćwiczenie na dół ciała — brak pionowego nacisku na kręgosłup i rzepkę.",
                videoSearchQuery = "Hip Thrust ze sztangą prawidłowa technika"
            )
            "box squat" in l || "przysiad" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Box Squat", "Barbell Squat"),
                targetMuscles = "Mięśnie czworogłowe uda, pośladkowe, brzuch (stabilizacja)",
                steps = listOf(
                    "1. Ustaw za sobą ławkę lub skrzynię na wysokości, przy której kąt w kolanie nie schodzi poniżej 90°.",
                    "2. Zacznij ruch od cofnięcia bioder w tył i powoli (2 sekundy) usiądź delikatnie na ławce, nie rozluźniając brzucha.",
                    "3. Pilnuj, aby kolana szły w linii palców stóp (nie schodziły się do środka).",
                    "4. Z wydechem wstań dynamicznie w górę."
                ),
                kneeAndHeartSafety = "OCHRONA KOLAN: Ławka pod pośladkami blokuje niebezpieczną głęboką fazę (<85°), chroniąc rzepkę i więzadła.",
                videoSearchQuery = "Box Squat przysiad do ławki technika"
            )
            "uginanie nóg" in l || "dwugłow" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Lying Leg Curls", "Seated Leg Curl"),
                targetMuscles = "Mięśnie kulszowo-goleniowe (dwugłowe uda — główny stabilizator kolana)",
                steps = listOf(
                    "1. Połóż się na maszynie tak, aby oś obrotu maszyny pokrywała się z osią Twojego kolana, a wałek leżał nad ścięgnem Achillesa.",
                    "2. Przyklej biodra do ławki (nie odrywaj pośladków podczas uginania!).",
                    "3. Z wydechem ugnij nogi, przyciągając wałek w stronę pośladków i opuszczaj powoli przez 2–3 sekundy."
                ),
                kneeAndHeartSafety = "OCHRONA KOLAN: Silny mięsień dwugłowy uda działa jak naturalne więzadło ACL, chroniąc kolano od tyłu.",
                videoSearchQuery = "Uginanie nóg leżąc na maszynie technika"
            )
            "rzymsk" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Hyperextensions (Back Extensions)", "Hyperextensions With No Hyperextension Bench"),
                targetMuscles = "Pośladki, mięśnie dwugłowe uda, prostowniki grzbietu",
                steps = listOf(
                    "1. Ustaw podparcie ławki rzymskiej poniżej kolców biodrowych, aby ruch zachodził w biodrze, a nie w lędźwiach.",
                    "2. Opuszczaj tułów z prostymi plecami do momentu rozciągnięcia tyłu ud.",
                    "3. Wróć do linii prostej ciała napinając mocno pośladki (nie wyginaj pleców w przeprost!)."
                ),
                kneeAndHeartSafety = "OCHRONA STAWÓW: Zero obciążenia dla kolan, świetne wzmocnienie tylnej taśmy mięśniowej.",
                videoSearchQuery = "Wznosy tułowia na ławce rzymskiej technika"
            )
            "odwodzenie" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Thigh Abductor", "Hip Abduction"),
                targetMuscles = "Mięsień pośladkowy średni i mały (stabilizatory miednicy i kolana)",
                steps = listOf(
                    "1. Usiądź stabilnie w maszynie, oprzyj plecy i ustaw poduszki po zewnętrznej stronie kolan.",
                    "2. Rozwiedź nogi na zewnątrz, przytrzymaj 1 sekundę w spięciu pośladków i powoli wróć."
                ),
                kneeAndHeartSafety = "OCHRONA KOLAN: Wzmacnia pośladek średni, który zapobiega zapadaniu się kolan do środka podczas chodzenia i ćwiczeń.",
                videoSearchQuery = "Odwodzenie nóg na maszynie pośladki technika"
            )
            "łydk" in l || "wspięcia" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Standing Calf Raises", "Seated Calf Raise"),
                targetMuscles = "Mięsień brzuchaty i płaszczkowaty łydki",
                steps = listOf(
                    "1. Stań przednią częścią stóp na podwyższeniu, pięty opuść nisko w dół (pełne rozciągnięcie).",
                    "2. Wyjdź wysoko na palce, zatrzymaj na 1–2 sekundy na górze i powoli opuść."
                ),
                kneeAndHeartSafety = "WSKAZÓWKA: Trzymaj kolana minimalnie odblokowane (bez twardego przeprostu w stawie kolanowym).",
                videoSearchQuery = "Wspięcia na palce łydki technika"
            )
            "skos" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Incline Dumbbell Press", "Barbell Incline Bench Press - Medium Grip"),
                targetMuscles = "Górna część mięśnia piersiowego (obojczykowa), przedni akton barków, triceps",
                steps = listOf(
                    "1. Ustaw oparcie ławki pod kątem 30° (wyższy kąt przejmuje pracę na barki).",
                    "2. Ściągnij łopatki, opuszczaj hantle z łokciami pod kątem ~45° od tułowia i wyciśnij z wydechem."
                ),
                kneeAndHeartSafety = "OCHRONA SERCA: Oddychaj płynnie w każdym powtórzeniu — zero wstrzymywania oddechu.",
                videoSearchQuery = "Wyciskanie hantli na ławce skośnej technika"
            )
            "rozpiętk" in l || "butterfly" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Butterfly", "Dumbbell Flyes"),
                targetMuscles = "Mięsień piersiowy większy (rozciągnięcie i spięcie wewnętrzne)",
                steps = listOf(
                    "1. Oprzyj łopatki o oparcie, ustaw rączki tak, aby dłonie były na wysokości klatki piersiowej.",
                    "2. Zbliż ramiona przed klatką z lekko ugiętymi łokciami, przytrzymaj spięcie klatki i powoli rozciągnij."
                ),
                kneeAndHeartSafety = "OCHRONA BARKÓW: Nie cofaj łokci zbyt głęboko za linię pleców.",
                videoSearchQuery = "Rozpiętki na maszynie Butterfly technika"
            )
            "dip" in l || "poręcz" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Dips - Chest Version", "Dips - Triceps Version"),
                targetMuscles = "Dolna część klatki piersiowej, triceps, przedni akton barku",
                steps = listOf(
                    "1. Chwyć poręcze, ściągnij barki w dół (od uszu) i lekko pochyl tułów do przodu.",
                    "2. Zejdź do kąta ok. 90° w łokciach i z wydechem wyciśnij ciało w górę."
                ),
                kneeAndHeartSafety = "WSKAZÓWKA: Nie schodź zbyt głęboko poniżej 90° w łokciu, aby nie przeciążać torebki stawowej barku.",
                videoSearchQuery = "Pompki na poręczach Dipy technika"
            )
            "wyciskanie sztangi" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Barbell Bench Press - Medium Grip"),
                targetMuscles = "Mięsień piersiowy większy, przedni akton barków, triceps",
                steps = listOf(
                    "1. Ściągnij łopatki w dół i do siebie, stopy oprzyj stabilnie o podłogę.",
                    "2. Opuszczaj sztangę na dolną część klatki z łokciami pod kątem ~45–60° (nie 90°!).",
                    "3. Wyciśnij sztangę w górę wraz z płynnym wydechem."
                ),
                kneeAndHeartSafety = "OCHRONA SERCA: Unikaj manewru Valsalvy (wstrzymywania powietrza przy dużym ciśnieniu).",
                videoSearchQuery = "Wyciskanie sztangi leżąc prawidłowa technika"
            )
            "wyciskanie hantli na ławce" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Dumbbell Bench Press"),
                targetMuscles = "Mięsień piersiowy większy, przedni akton barków, triceps",
                steps = listOf(
                    "1. Ściągnij łopatki w ławkę, opuszczaj hantle powoli z łokciami pod kątem ~45° od ciała.",
                    "2. Z wydechem wyciśnij hantle w górę nad klatkę piersiową (nie zderzaj hantli na górze)."
                ),
                kneeAndHeartSafety = "WSKAZÓWKA: Hantle pozwalają na bezpieczniejsze ustawienie nadgarstków i barków niż sztywna sztanga.",
                videoSearchQuery = "Wyciskanie hantli na ławce płaskiej technika"
            )
            "wiosłowanie hantlem" in l || "jednorącz" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("One-Arm Dumbbell Row"),
                targetMuscles = "Mięsień najszerszy grzbietu, równoległoboczny, tylny akton barku",
                steps = listOf(
                    "1. Oprzyj dłoń i kolano o ławkę, plecy ustaw prosto równolegle do podłogi.",
                    "2. Przyciągnij hantel po łuku w stronę biodra (jakbyś chował go do kieszeni spodni).",
                    "3. Opuść powoli, rozciągając łopatkę."
                ),
                kneeAndHeartSafety = "OCHRONA KRĘGOSŁUPA: Podparcie ręką o ławkę całkowicie odciąża odcinek lędźwiowy i kolana.",
                videoSearchQuery = "Wiosłowanie hantlem jednorącz w oparciu o ławkę"
            )
            "wiosłowanie" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Bent Over Barbell Row", "Seated Cable Rows"),
                targetMuscles = "Mięsień najszerszy grzbietu, czworoboczny, równoległoboczny",
                steps = listOf(
                    "1. Pochyl tułów do przodu (ok. 45°), wypnij klatkę piersiową i zablokuj brzuch.",
                    "2. Przyciągnij ciężar w stronę dolnej części brzucha/bioder, prowadząc łokcie blisko ciała.",
                    "3. Przytrzymaj spięcie łopatek i powoli opuść."
                ),
                kneeAndHeartSafety = "WSKAZÓWKA: Nie szarp ciężaru prostowaniem pleców.",
                videoSearchQuery = "$name prawidłowa technika"
            )
            "dolnego" in l || "przyciąg" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Seated Cable Rows"),
                targetMuscles = "Środek pleców (równoległoboczny, czworoboczny), najszerszy grzbietu",
                steps = listOf(
                    "1. Usiądź z lekko ugiętymi kolanami, wyprostuj plecy i wypnij klatkę.",
                    "2. Przyciągnij uchwyt do brzucha, ściągając mocno łopatki do siebie, i powoli wróć."
                ),
                kneeAndHeartSafety = "WSKAZÓWKA: Nie bujaj tułowiem w przód i w tył — ruch wykonują łopatki i ramiona.",
                videoSearchQuery = "Przyciąganie linki wyciągu dolnego siedząc technika"
            )
            "podciąg" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Pullups", "Chin-Up"),
                targetMuscles = "Mięsień najszerszy grzbietu, biceps, brzuch",
                steps = listOf(
                    "1. Zawiśnij na drążku, zacznij ruch od ściągnięcia łopatek w dół.",
                    "2. Podciągnij klatkę piersiową w stronę drążka i opuszczaj się kontrolowanie."
                ),
                kneeAndHeartSafety = "WSKAZÓWKA: Zero obciążenia dla kolan i kręgosłupa (naturalna dekompresja kręgów).",
                videoSearchQuery = "Podciąganie na drążku prawidłowa technika"
            )
            "ściąganie" in l || "drążk" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Wide-Grip Lat Pulldown", "Close-Grip Front Lat Pulldown"),
                targetMuscles = "Mięsień najszerszy grzbietu (szerokość pleców), obły większy",
                steps = listOf(
                    "1. Chwyć drążek nieco szerzej niż barki, lekko odchyl tułów w tył (ok. 15°).",
                    "2. Opuść barki w dół i ściągnij drążek do górnej części klatki piersiowej.",
                    "3. Kontroluj powrót ciężaru w górę."
                ),
                kneeAndHeartSafety = "WSKAZÓWKA: Zawsze ściągaj drążek przed głowę do klatki (nigdy za kark!).",
                videoSearchQuery = "Ściąganie drążka wyciągu górnego do klatki technika"
            )
            "wznosy" in l || "bokiem" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Side Lateral Raise"),
                targetMuscles = "Środkowy akton mięśnia naramiennego (szerokość barków)",
                steps = listOf(
                    "1. Stań prosto, trzymaj hantle z lekko ugiętymi łokciami.",
                    "2. Unieś ramiona na boki (lekko przed linią ciała) do wysokości barków (90°) i powoli opuść."
                ),
                kneeAndHeartSafety = "WSKAZÓWKA: Nie zadzieraj barków (kapturów) do uszu i nie bujaj biodrami.",
                videoSearchQuery = "Wznosy hantli bokiem technika"
            )
            "face pull" in l || "odwrotne" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Face Pull", "Reverse Flyes"),
                targetMuscles = "Tylny akton barku, stożek rotatorów, mięśnie międzyłopatkowe",
                steps = listOf(
                    "1. Ustaw linkę wyciągu na wysokości twarzy, chwyć sznur od góry lub od dołu.",
                    "2. Przyciągnij końce sznura w stronę uszu/czoła, rotując dłonie na zewnątrz.",
                    "3. Przytrzymaj 1 sekundę z tyłu i powoli wróć."
                ),
                kneeAndHeartSafety = "ZDROWIE BARKÓW: Najlepsze ćwiczenie profilaktyczne chroniące stawy barkowe i poprawiające postawę.",
                videoSearchQuery = "Face Pull prawidłowa technika"
            )
            "żołnier" in l || "ohp" in l || "siedząc" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Standing Military Press", "Dumbbell Shoulder Press"),
                targetMuscles = "Mięśnie naramienne (barki), triceps, góra klatki",
                steps = listOf(
                    "1. Napnij mocno brzuch i pośladki, prowadź łokcie lekko przed linią tułowia.",
                    "2. Wyciśnij ciężar pionowo nad głowę wraz z wydechem i opuszczaj przez 2 sekundy."
                ),
                kneeAndHeartSafety = "OCHRONA KRĘGOSŁUPA: Wersja siedząc z oparciem pleców dodatkowo odciąża lędźwie i kolana.",
                videoSearchQuery = "$name prawidłowa technika"
            )
            "młotkow" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Hammer Curls"),
                targetMuscles = "Mięsień ramienny, ramienno-promieniowy (przedramię) i dwugłowy ramienia (biceps)",
                steps = listOf(
                    "1. Trzymaj hantle chwytem neutralnym (kciuki skierowane do góry, jak młotek).",
                    "2. Przyklej łokcie do tułowia, ugnij przedramiona z wydechem i powoli opuść."
                ),
                kneeAndHeartSafety = "WSKAZÓWKA: Chwyt młotkowy jest najbezpieczniejszy dla nadgarstków i łokci.",
                videoSearchQuery = "Uginanie ramion młotkowe z hantlami technika"
            )
            "triceps" in l || "prostowanie ramion" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Triceps Pushdown", "Triceps Pushdown - Rope Attachment"),
                targetMuscles = "Mięsień trójgłowy ramienia (triceps)",
                steps = listOf(
                    "1. Stań przed wyciągiem, przyklej łokcie nieruchomo do boków żeber.",
                    "2. Wyprostuj przedramiona w dół do pełnego napięcia tricepsa i powoli wróć do kąta ~85°."
                ),
                kneeAndHeartSafety = "WSKAZÓWKA: Ruszają się wyłącznie przedramiona — ramię i bark stoją w miejscu.",
                videoSearchQuery = "Prostowanie ramion na wyciągu górnym triceps technika"
            )
            "francusk" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("EZ-Bar Skullcrusher", "Lying Triceps Press"),
                targetMuscles = "Głowa długa mięśnia trójgłowego ramienia (triceps)",
                steps = listOf(
                    "1. Połóż się na ławce, unieś sztangę łamaną/hantle i odchyl ramiona lekko w stronę za głowę.",
                    "2. Ugnij same łokcie, opuszczając ciężar za czoło, i z wydechem wyprostuj."
                ),
                kneeAndHeartSafety = "OCHRONA ŁOKCI: Prowadzenie ciężaru lekko za głowę (zamiast do nosa) odciąża stawy łokciowe.",
                videoSearchQuery = "Wyciskanie francuskie leżąc technika"
            )
            "allah" in l || "brzuch" in l -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Cable Crunch", "Ab Crunch Machine"),
                targetMuscles = "Mięsień prosty brzucha",
                steps = listOf(
                    "1. Uklęknij przed wyciągiem (na miękkiej macie pod kolana!), trzymając sznur przy skroniach.",
                    "2. Z wydechem zwiń kręgosłup w dół („schowaj żebra do bioder”), nie siadając pośladkami na piętach."
                ),
                kneeAndHeartSafety = "OCHRONA KOLAN: Zawsze podłóż grubą matę pod kolana lub wykonuj spięcia na maszynie siedząc.",
                videoSearchQuery = "Allahy spięcia brzucha na wyciągu technika"
            )
            else -> ExerciseGuideInfo(
                title = name,
                englishDbKeywords = listOf("Dumbbell Bicep Curl", "Barbell Curl"),
                targetMuscles = "Mięsień dwugłowy ramienia (biceps) oraz przedramię",
                steps = listOf(
                    "1. Stań prosto, przyklej łokcie nieruchomo do boków tułowia.",
                    "2. Wykonaj pełne ugięcie w stawie łokciowym (bez bujania plecami) i opuszczaj przez 2 sekundy."
                ),
                kneeAndHeartSafety = "WSKAZÓWKA: Kontrolowana faza opuszczania buduje obwód ramienia znacznie szybciej niż bujanie dużym ciężarem.",
                videoSearchQuery = "$name prawidłowa technika"
            )
        }
    }
}

@Composable
fun ExerciseAtlasCard(
    currentExerciseName: String,
    allCatalogExercises: List<String>,
    onSelectExercise: (String) -> Unit,
    onCloseAtlas: () -> Unit
) {
    val context = LocalContext.current
    val voiceCue = remember { VoiceCueHelper(context) }
    var inspectedName by remember(currentExerciseName) { mutableStateOf(currentExerciseName) }
    var searchQuery by remember { mutableStateOf("") }
    val guide = remember(inspectedName) { ExerciseAtlasRepository.getGuideForExercise(inspectedName) }

    var dbExercises by remember { mutableStateOf<List<FreeDbExerciseEntry>>(emptyList()) }
    var matchedDbEntry by remember { mutableStateOf<FreeDbExerciseEntry?>(null) }
    var loadedBitmaps by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var loadingImages by remember { mutableStateOf(true) }
    var animatePhotos by remember { mutableStateOf(true) }
    var activePhotoIdx by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) { onDispose { voiceCue.shutdown() } }

    // Pobranie bazy 870+ cwiczen (z lokalnym cachem w pamieci telefonu)
    LaunchedEffect(Unit) {
        dbExercises = ExerciseAtlasRepository.loadFreeExerciseDatabase(context)
    }

    // Dopasowanie cwiczenia i pobranie prawdziwych zdjec 0.jpg (Start) i 1.jpg (Koniec)
    LaunchedEffect(inspectedName, dbExercises) {
        if (dbExercises.isEmpty()) return@LaunchedEffect
        loadingImages = true
        val match = ExerciseAtlasRepository.findBestDbMatch(inspectedName, dbExercises, guide.englishDbKeywords)
        matchedDbEntry = match
        loadedBitmaps = if (match != null && match.imagePaths.isNotEmpty()) {
            ExerciseAtlasRepository.loadExerciseBitmaps(context, match.imagePaths)
        } else {
            emptyList()
        }
        activePhotoIdx = 0
        loadingImages = false
    }

    // Plynne przelaczanie zdjecia Faza 1 (0.jpg) <-> Faza 2 (1.jpg) co 1.2s (jak animowany GIF ruchu!)
    LaunchedEffect(loadedBitmaps.size, animatePhotos) {
        if (loadedBitmaps.size >= 2 && animatePhotos) {
            while (true) {
                delay(1200L)
                activePhotoIdx = (activePhotoIdx + 1) % loadedBitmaps.size
            }
        }
    }

    val filteredDbSearch = remember(searchQuery, dbExercises) {
        val q = searchQuery.trim()
        if (q.length < 2) emptyList()
        else dbExercises.filter { it.name.contains(q, ignoreCase = true) || it.primaryMuscles.contains(q, ignoreCase = true) }.take(15)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF161F2C)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onCloseAtlas,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Wróć do treningu")
                }

                IconButton(
                    onClick = {
                        val fullSpeech = "${guide.title}. ${guide.steps.joinToString(" ")} ${guide.kneeAndHeartSafety}"
                        voiceCue.testSpeakNow(fullSpeech)
                    }
                ) {
                    Icon(Icons.Default.VolumeUp, contentDescription = "Przeczytaj na glos", tint = Color(0xFF4ADE80))
                }
            }

            Text("Twoje ćwiczenia (kliknij, aby zobaczyć zdjęcia i technikę):", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                allCatalogExercises.forEach { ex ->
                    FilterChip(
                        selected = inspectedName.equals(ex, ignoreCase = true),
                        onClick = {
                            inspectedName = ex
                            onSelectExercise(ex)
                        },
                        label = { Text(ex) }
                    )
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Szukaj w pełnej bazie 870+ ćwiczeń (np. Dumbbell, Row, Glute, Curl)") },
                modifier = Modifier.fillMaxWidth()
            )

            if (filteredDbSearch.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    filteredDbSearch.forEach { dbItem ->
                        AssistChip(
                            onClick = {
                                inspectedName = dbItem.name
                                onSelectExercise(dbItem.name)
                                searchQuery = ""
                            },
                            label = { Text("${dbItem.name} (${dbItem.primaryMuscles})") }
                        )
                    }
                }
            }

            Text(guide.title, style = MaterialTheme.typography.titleMedium, color = Color(0xFF4ADE80))
            matchedDbEntry?.let { entry ->
                Text("Baza Free-Exercise-DB: ${entry.name} • Sprzęt: ${entry.equipment}", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            }
            Text("Zaangażowane mięśnie: ${guide.targetMuscles}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF60A5FA))

            // PRAWDZIWE ZDJECIA Z ATLASU FREE-EXERCISE-DB (Animacja Faza 1 <-> Faza 2 lub Obok Siebie)
            if (loadingImages) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF0D1117)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Pobieram zdjęcia instruktażowe z Atlasu...", color = Color.Gray)
                }
            } else if (loadedBitmaps.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (animatePhotos) "Ruch: Faza ${activePhotoIdx + 1} z ${loadedBitmaps.size}" else "Widok: Faza 1 i Faza 2 obok siebie",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFACC15)
                    )
                    FilterChip(
                        selected = animatePhotos,
                        onClick = { animatePhotos = !animatePhotos },
                        label = { Text(if (animatePhotos) "Animacja: WŁ" else "Pokaż obok siebie") }
                    )
                }

                if (animatePhotos || loadedBitmaps.size == 1) {
                    val bmp = loadedBitmaps[activePhotoIdx.coerceIn(0, loadedBitmaps.size - 1)]
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = guide.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black)
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        loadedBitmaps.take(2).forEachIndexed { idx, bmp ->
                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Faza ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(175.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                                Text(if (idx == 0) "1. Start" else "2. Koniec", style = MaterialTheme.typography.labelSmall, color = Color(0xFF4ADE80))
                            }
                        }
                    }
                }
            }

            Text("Jak wykonać krok po kroku:", style = MaterialTheme.typography.titleSmall)
            guide.steps.forEach { step ->
                Text(step, style = MaterialTheme.typography.bodySmall)
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = guide.kneeAndHeartSafety,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF4ADE80),
                    modifier = Modifier.padding(10.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val q = Uri.encode(guide.videoSearchQuery)
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$q")))
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PlayCircle, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Wideo (YT)")
                }

                Button(
                    onClick = {
                        onSelectExercise(inspectedName)
                        onCloseAtlas()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Ćwicz to teraz")
                }
            }
        }
    }
}