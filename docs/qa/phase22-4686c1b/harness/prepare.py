from pathlib import Path
import re
def save(f,s):Path('ext/'+f+'.kt').write_text(s)
def src(f):return Path('s/'+f+'.kt').read_text()
s=src('data/db/BioEntities')
s=re.sub(r'(?ms)^@Entity\(.*?\)\s*\n(?=data class)','',s)
s=re.sub(r'@(PrimaryKey|ColumnInfo)(?:\([^\n)]*\))?', '',s)
save('BioEntities',re.sub(r'(?m)^import androidx.*','',s))
for f in 'nutrition/CalorieTargetService checkin/CheckInDataSource profile/ProfileDataSource strength/TrainingDataSource body/BodyDataSource readiness/ReadinessDataSource kitchen/KitchenRepository dishes/DishLibraryService dishes/RecipeService dishes/DishService dishes/RecipeLinkService'.split():
 s=src('data/'+f)
 s=re.sub(r'(?ms)^class (?:Room\w+|HttpPageFetcher)\(.*?^\}\s*','',s)
 s=re.sub(r'(?m)^import (?:androidx[.].*|com.bioos.data.db.BioDa\w+|okhttp3.*)$','',s)
 save(f.split('/')[1],s)
save('BrainReply','package com.bioos.domain.voice\n'+'\n'.join(l for l in src('domain/voice/VoiceEngine').splitlines() if l.startswith(('data class BrainReply','data class AddedRef'))))
save('BuildConfig','package com.bioos\nobject BuildConfig { const val BUILD_TYPE="gpt" }')
save('BioLog','package com.bioos.core.log\nobject BioLog { fun i(s:String){}; fun e(s:String,t:Throwable?=null){}; fun w(s:String,t:Throwable?=null){} }')
save('Cycle','''package com.bioos.data.cycle
import com.bioos.domain.cycle.*
class Period(val startDayKey:String)
class CycleRepository {
fun periods():List<Period> = error("not enabled")
fun assess(p:List<Period>,s:String):CycleAssessment=error("not enabled")
fun effectiveSettings():CycleSettings=error("not enabled")
}''')
files='core/ai/AiParsers data/profile/ProfileMapper data/profile/ProfileRepository data/profile/SaveProfileAction data/readiness/ReadinessRepository data/body/BodyRepository data/body/PhotoStorage data/strength/TrainingService data/checkin/CheckInService data/dishes/RecipeKitchenService data/products/ProductRepository data/products/ProductPickerController data/kitchen/KitchenBrain data/kitchen/KitchenChatController data/kitchen/RecipeProposalService data/kitchen/CodeReply domain/diag/Timing domain/ingredients/ProductRefs domain/voice/VoiceText domain/voice/TranscriptReview domain/voice/Phonetic'.split()
Path('ext.lst').write_text(''.join(f's/{f}.kt\n' for f in files)+''.join(f'{f}\n' for f in sorted(Path('ext').glob('*.kt'))))
save('VoiceText',re.sub(r'(?ms)^object Wav \{.*?^\}\s*','',src('domain/voice/VoiceText')))
save('SQLException','package android.database\nclass SQLException:RuntimeException()')
save('OffRateLimitException','package com.bioos.data.products\n'+next(i for i in src('data/products/OffClient').splitlines() if i.startswith('class OffRateLimitException')))
files.remove('domain/voice/VoiceText')
files+='domain/hrv/HrvRecording domain/hrv/RrFilter domain/hrv/HrPacket core/ai/AiMicroFields data/kitchen/AskModeSetting domain/products/AiEstimate domain/nutrition/ProductLogTitle data/dishes/StrictIngredientMatcher domain/ingredients/ChoiceMemory domain/ingredients/IngredientRecognizer domain/ingredients/IngredientDict domain/ingredients/PolishMorphology'.split()
Path('ext.lst').write_text(''.join(f's/{f}.kt\n' for f in files)+''.join(f'{f}\n' for f in sorted(Path('ext').glob('*.kt'))))
files+="domain/ingredients/RefFoodAsset domain/ingredients/UsdaProductBuilder domain/ingredients/IndexCache".split()
Path('ext.lst').write_text(''.join(f's/{f}.kt\n' for f in files)+''.join(f'{f}\n' for f in sorted(Path('ext').glob('*.kt'))))
