from pathlib import Path
src=Path('tmp/integrate')
out=Path('tmp/acceptance')
out.mkdir(exist_ok=True)
def generate(cls,marker,methods):
    text=(src/('QA'+cls+'.kt')).read_text().split(marker)[0]
    assert 'class QA'+cls in text
    text=text.replace('class QA'+cls,'class Audit'+cls)
    (out/('Audit'+cls+'.kt')).write_text(text+methods+'\n}\n')
generate('CheckInServiceTest','    @Test fun qaReportAcrossGoals',r'''
    @Test fun B03_rejectOldMassReportAfterCut() = runBlocking {
        build(); start(); withPlan(); adaptiveMassTooFast(); engineChangedTargetToday()
        val r = (service.generate() as CheckInService.GenerateOutcome.Created).report
        val index = r.report.changes.indexOfFirst { it is Change.KcalOffset }
        assertTrue(index>=0)
        val prev = (profiles.state.value as ProfileState.Ready).profile
        val p = prev.copy(goal=Goal.CUT,paceKgPerWeek=0.5f,targetWeightKg=70f)
        val saved=com.bioos.data.profile.SaveProfileAction(profiles){override=null}
            .run(com.bioos.domain.profile.ProfileDraft.fromProfile(p),prev)
        assertTrue(saved is com.bioos.data.profile.SaveProfileAction.Outcome.Saved)
        val before=calories.refresh()!!.targetKcal
        val outcome=service.decide(r.weekKey,index,true)
        assertFalse("old report applied: $outcome",outcome is CheckInService.DecideOutcome.Applied)
        assertNull(override)
        assertEquals(before,calories.decision.value?.targetKcal)
    }
    @Test fun B04_doNotAcceptTwoFormulaChangesInTwentyFourHours() = runBlocking {
        build(); start(); withPlan(); massTooFast()
        val r=(service.generate() as CheckInService.GenerateOutcome.Created).report
        val first=service.decide(r.weekKey,r.report.changes.indexOfFirst {it is Change.KcalOffset},true)
        assertTrue(first is CheckInService.DecideOutcome.Applied)
        val prior=override
        nowMs+=dayMs; massTooFast()
        val next=(service.generate() as? CheckInService.GenerateOutcome.Created)?.report
        if(next!=null) {
            val index=next.report.changes.indexOfFirst{it is Change.KcalOffset}
            if(index>=0){
                val result=service.decide(next.weekKey,index,true)
                assertFalse("next day applied: $result",result is CheckInService.DecideOutcome.Applied)
            }
        }
        assertEquals(prior,override)
    }
''')
generate('RecipeProposalTest','    @Test fun qaKitchenRoutes',r'''
    @Test fun B09_missingMainIngredientIsNotSeasoning() = runBlocking {
        val world=World(qaCatalog())
        val id=world.conversation()
        val c=world.controller(id)
        world.llm.reply("""{"name":"Obiad","servings":2,"time_min":35,"ingredients":[{"name":"ryż","amount":100,"unit":"g"},{"name":"filet z dorsza"},{"name":"tymianek"}],"steps":["Ugotuj ryż.","Dopraw do smaku."]}""")
        c.send("zaproponuj szybki obiad z ryżem i dorszem",askAi=true)
        c.join()
        assertTrue(world.llm.calls.isNotEmpty())
        val v=c.state.value.proposal
        assertFalse("skipped="+v?.skippedSeasonings,v?.allReady==true)
    }
    @Test fun B10_doNotAddCommandAsProduct() = runBlocking {
        val world=World(qaCatalog())
        val id=world.conversation()
        val c=world.controller(id)
        c.send("100 g ryżu i 50 g cebuli"); c.join()
        assertTrue(world.repo().draft(id).ingredients.isNotEmpty())
        c.send("zwiększ porcje ×2"); c.join()
        val lines=world.repo().draft(id).ingredients
        assertTrue(lines.toString(), lines.none { "zwiększ" in it.name })
    }
''')

