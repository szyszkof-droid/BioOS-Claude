package qa
import com.bioos.domain.strength.*
import com.bioos.domain.profile.*
import com.bioos.domain.body.*
import com.bioos.domain.checkin.*
import com.bioos.domain.nutrition.*
import com.bioos.domain.dishes.*
import com.bioos.domain.cooking.*
import com.bioos.domain.kitchen.*
import com.bioos.domain.products.*

private const val today = "2026-12-21"
private fun day(ago:Int) = DayKeys.plusDays(today,-ago.toLong())
private val p = validProfile().copy(ageYears=38,heightCm=196)
private val ctx=CorrectionContext(Goal.MASS,275,targetKcal=2950,diet=Adherence(7,7),training=Adherence(3,3))
private fun rep(id:String,s:Signals,c:CorrectionContext=ctx) {
 val r=WeeklyCorrection.decide(s,c)
 println("$id ${r.verdictKind} ${r.matchedRules} changes=${r.changes.map{it::class.simpleName}} | ${r.verdict}")
}
private fun strength(){
 val spec=ProgressionSpec(RepRange(8,12),2.5f,30f)
 fun set(w:Float=60f,r:Int=12,rir:Int=2)=LoggedSet(w,r,rir)
 fun session(vararg x:LoggedSet)=SessionSets(1,1,x.toList())
 fun progress(id:String,vararg h:SessionSets, exp:Experience=Experience.INTERMEDIATE,deload:Boolean=false){
   val a=DoubleProgression.next(spec,h.toList(),deload,exp)
   println("$id ${a.kind} ${a.weightKg}x${a.targetReps} stall=${a.stalledSessions}")
 }
 val easy=session(*Array(3){set(60f,15,4)})
 progress("T01",easy,exp=Experience.BEGINNER)
 progress("T02",easy)
 progress("T03",session(set(20f,4,5),set(55f,5,4),set(),set()))
 progress("T04",session(set(54f,10,3)),session(set()))
 progress("T05",session(set(60f,8,3)),session(set()))
 progress("T06",session(set(54f,10,3)),session(set(54f,10,3)),session(set()))
 progress("T07",session(set(54f,10,1)),session(set()))
 progress("T08",session(set(60f,12,2)),deload=true)
 progress("T09",session(set(20f,4,5),set(55f,5,4)))
 val now=100L*86400000
 val keys=listOf("bench_bb","bench_db","incline_db")
 fun record(k:String,d:Int,w:Float,r:Int,rir:Int)=SetRecord(k,d.toLong(),now-d*86400000L,w,r,rir)
 fun series(w:Float,r:Int) = keys.flatMap { k ->
   listOf(44,37,26,19).map { record(k,it,60f,12,3) } + listOf(12,7,1).mapIndexed { i,d->record(k,d,w,r-i,1) }
 }
 val add=series(62.5f,10)
 for((id,rs) in listOf("step" to add, "decline" to series(60f,9),"below" to series(62.5f,5))) {
  println("T10-$id ${StrengthTrend.compute(rs,now)} ${FatigueDetector.evaluate(rs,now)}")
 }
 val old=record("bench_bb",6,60f,12,2)
 val load=record("bench_bb",1,62.5f,8,2)
 val pair=listOf(old,load)
 println("T11 "+StrengthTrend.analyzeExercises(pair))
 println("T12 "+StrengthTrend.analyzeExercises(pair+listOf(old.copy(sessionId=11,timestampMs=now-11*86400000L),old.copy(sessionId=16,timestampMs=now-16*86400000L))))
 println("T13 "+StrengthTrend.analyzeExercises(listOf(old,record("bench_bb",1,54f,10,3))))
 val exact=add.map{if(it.weightKg==62.5f)it.copy(reps=8)else it}
 println("T14 ${StrengthTrend.compute(exact,now)} ${FatigueDetector.evaluate(exact,now)}")
 val wups=keys.flatMap{k->listOf(12,7,1).map{record(k,it,57f,4,4)}}
 println("T15 warmups-only-effect ${FatigueDetector.evaluate(exact+wups,now)}")
 val near=keys.flatMap{k->listOf(12,7,1).map{record(k,it,62.5f,4,4)}}
 println("T15b same-load-warmups ${FatigueDetector.evaluate(exact+near,now)}")
 val many=exact+keys.flatMap{k->listOf(12,7,1).flatMap{d->listOf(record(k,d,62.5f,8,1),record(k,d,62.5f,8,1))}}
 println("T15c "+FatigueDetector.evaluate(many,now)+" withPrimer="+FatigueDetector.evaluate(many+near,now))
 println("T14b "+StrengthTrend.compute(exact.filter{it.sessionId !in setOf(26L,19L)},now))
 val block=TrainingBlock(day(21),5,null)
 for(f in listOf(false,true)) println("T16 ${Mesocycle.evaluate(today,block,f,Experience.INTERMEDIATE)}")
 val planX=PlanGenerator.generate(PlanInput(3,EquipmentTier.GYM)).plan!!
 val wrong=planX.copy(days=planX.days.map{it.copy(items=it.items+PlanItem("ghost",MuscleGroup.BICEPS))})
 fun buildX(index:Int)=WorkoutBuilder.build(wrong,index,Experience.INTERMEDIATE,3,Mesocycle.evaluate(today,block,false,Experience.INTERMEDIATE).week,80f){emptyList()}
 println("T18b input="+wrong.days.first().items.size+" built="+buildX(0).size+" invalidDay="+buildX(66).size)
 val previous=SessionSets(1,now-21*86400000L,listOf(set()))
 progress("T17",previous)
 for(tier in EquipmentTier.entries){
   val plan=PlanGenerator.generate(PlanInput(3,tier)).plan!!
   println("T18 $tier tiers="+plan.exercises().map{ExerciseCatalog.get(it.exerciseId)!!.tier}.distinct()+" groups="+plan.exercises().map{it.group}.distinct())
 }
 val s=Signals(0.35,0.3,0.1,0.0,0.6,0.6,chestDelta4w=1.6,bicepsDelta4w=0.0)
 rep("T19 without biceps",s,ctx.copy(plannedGroups=setOf(MuscleGroup.CHEST,MuscleGroup.BACK)))
 rep("T20 with biceps",s)
 rep("T21 HRV",s,ctx.copy(hrvWeekly=listOf(40.0,45.0,50.0),sleepHours=5.5,diet=Adherence(1,7)))
}
private fun diet(){
 val w=(0..20).map{ WeightEntry(day(it),if(it<7) 79.9f else 80f) }
 val base=AdaptiveCalories.Input(p,today,w,(1..14).map{DayIntake(day(it),2250)},CalorieTargetState(3050,day(9),Goal.MASS,3000),null)
 fun calc(id:String,x:AdaptiveCalories.Input):CalorieTargetState?{
  val d=AdaptiveCalories.evaluate(x)
  println("$id ${d.mode} TDEE=${d.maintenanceKcal} kcal=${d.targetKcal} saved=${d.newState}")
  return d.newState
 }
 calc("D01",base)
 val s=Signals(-0.1,0.0,-0.6,0.3,0.5,0.4)
 rep("D02",s)
 rep("D03",s.copy(weightRate=0.0,bicepsDelta=0.0))
 val gaining=Signals(0.4,0.3,0.8,0.0,0.6,0.6)
 rep("D04",gaining)
 rep("D05",gaining.copy(chestDelta=0.0,thighDelta=0.0))
 rep("D06",gaining.copy(weightRate=0.7,waist2w=1.2))
 val stall=Signals(0.0,0.0,0.0,0.0,0.0,0.0)
 rep("D07",stall,ctx.copy(diet=Adherence(4,7)))
 rep("D08",stall,ctx.copy(training=Adherence(1,3)))
 for(n in listOf(0,1,2,3)){
  val ws=w.mapIndexed{i,e->e.copy(weightKg=if(i<n)82f else 80f)}
  val r=SignalsBuilder.build(today,ws,emptyList())
  println("D09 n=$n retained=${AdaptiveCalories.removeWaterSpikes(ws,1.5f).size} checkIn=${r.weightRate}")
  calc("D09 n=$n",base.copy(weights=ws,state=null))
  rep("D09 n=$n",r.copy(waist2w=0.8,bicepsDelta=0.0,chestDelta=0.0,thighDelta=0.0))
 }
 fun waist(d:Int,x:Double)=BodyMeasurement(day(d),0,mapOf(Site.WAIST to Reading(x,x)))
 for(n in listOf(9,10,14,21,22,25,28,35)){
  val r=SignalsBuilder.build(today,w,listOf(waist(n,85.0),waist(0,86.0)))
  println("D10 n=$n delta=${r.waist2w}")
 }
 println("D11 stale="+SignalsBuilder.build(today,w,listOf(waist(74,85.0),waist(60,86.0))).waist2w)
 val window=(1..7).map(::day)
 var state:CalorieTargetState?=base.state
 for(g in listOf(Goal.MASS,Goal.CUT,Goal.MAINTAIN)){
  val profile=p.copy(goal=g,paceKgPerWeek=when(g){Goal.CUT->0.5f;Goal.MASS->0.25f;else->0f},targetWeightKg=when(g){Goal.MASS->88f;Goal.CUT->75f;else->null})
  val target=DailyTargets.today(profile,0,null)
  println("D12 $g target=${target.proteinG} adherence="+AdherenceMath.protein(window.associateWith{132},window,target.proteinG,if(g==Goal.MASS)0.80 else 0.85))
  state=calc("D13 $g",base.copy(profile=profile,state=state))?:state
 }
 val low=p.copy(weightKg=50f,heightCm=150,ageYears=65,goal=Goal.CUT,paceKgPerWeek=0.25f,targetWeightKg=49f,sex=Sex.FEMALE)
 for(pr in listOf(p,low,p.copy(weightKg=145f,goal=Goal.CUT,targetWeightKg=120f))) for(st in listOf(0,100000)){
  val a=DailyTargets.today(pr,st,null)
  println("D14 ${pr.weightKg} steps=$st bmr=${DailyTargets.bmrKcal(pr)} floor=${DailyTargets.floorKcal(pr)} targets=$a sum=${a.proteinG*4+a.carbsG*4+a.fatG*9}")
 }
 calc("D15 min",base.copy(profile=low,weights=w.map{it.copy(weightKg=50f)},intake=base.intake.map{it.copy(kcal=1000)},state=null))
 calc("D16 max",base.copy(profile=p.copy(weightKg=165f,targetWeightKg=170f),weights=w.map{it.copy(weightKg=165f)},intake=base.intake.map{it.copy(kcal=6500)},state=null))
 calc("D17 lock-floor",base.copy(profile=p.copy(weightKg=100f,targetWeightKg=105f),state=CalorieTargetState(1900,day(1),Goal.MASS,1850),weights=w.map{it.copy(weightKg=100f)}))
 calc("D18",base.copy(intake=base.intake.take(9)))
 val dec=AdaptiveCalories.evaluate(base)
 println("D19 ${DailyTargets.forToday(p,dec,100000,null)}")
}

fun main(){strength();diet()}
