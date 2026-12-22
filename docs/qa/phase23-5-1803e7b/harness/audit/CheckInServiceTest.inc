    @Test fun qaReportAcrossGoals() = runBlocking {
        build()
        start()
        withPlan()
        adaptiveMassTooFast()
        val before = engineChangedTargetToday()
        val old = (service.generate() as CheckInService.GenerateOutcome.Created).report
        val idx = old.report.changes.indexOfFirst { it is Change.KcalOffset }
        val prev = (profiles.state.value as ProfileState.Ready).profile
        val p = prev.copy(goal = Goal.CUT, paceKgPerWeek = 0.5f, targetWeightKg = 70f)
        val save = com.bioos.data.profile.SaveProfileAction(profiles) { override = null }
            .run(com.bioos.domain.profile.ProfileDraft.fromProfile(p), prev)
        check(save is com.bioos.data.profile.SaveProfileAction.Outcome.Saved)
        val cut = calories.refresh()!!
        val result = service.decide(old.weekKey, idx, true)
        println("QA goal old=${old.report.goal} current=${(profiles.state.value as ProfileState.Ready).profile.goal} before=${before.targetKcal} cut=${cut.targetKcal} applied=$result override=$override after=${calories.decision.value?.targetKcal}")
    }

    @Test fun qaTwoChanges() = runBlocking {
        for (delta in listOf(0, 1)) {
            override=null
            build()
            start()
            withPlan()
            adaptiveMassTooFast()
            calSource.intake = (1..14).map { com.bioos.domain.nutrition.DayIntake(day(-it), 4100) }
            val before = engineChangedTargetToday()
            val old = (service.generate() as CheckInService.GenerateOutcome.Created).report
            val change = old.report.changes.filterIsInstance<Change.KcalOffset>().single()
            nowMs += delta * dayMs
            val result = service.decide(old.weekKey, old.report.changes.indexOf(change), true)
            println("QA double delta=$delta change=${change.deltaKcal} from=${before.newState?.previousKcal} morning=${before.targetKcal} tdee=${before.maintenanceKcal} after=${calories.decision.value?.targetKcal} applied=$result")
        }
    }

    @Test fun qaCheckInGap() = runBlocking {
        build()
        start()
        withPlan()
        adaptiveMassTooFast()
        engineChangedTargetToday()
        nowMs += dayMs
        val result = (service.generate() as CheckInService.GenerateOutcome.Created).report
        println("QA previous day generate=${result.report.changes.map {it.rule}} deferred=${result.report.deferred}")
    }
    @Test fun qaFormulaLock() = runBlocking {
        build()
        start()
        withPlan()
        massTooFast()
        val old = (service.generate() as CheckInService.GenerateOutcome.Created).report
        val idx = old.report.changes.indexOfFirst { it is Change.KcalOffset }
        val res = service.decide(old.weekKey, idx, true)
        println("QA first formula $res state=${calSource.state}")
        nowMs += dayMs
        massTooFast()
        val result = (service.generate() as CheckInService.GenerateOutcome.Created).report
        val idx2 = result.report.changes.indexOfFirst { it is Change.KcalOffset }
        val again = if (idx2 >= 0) service.decide(result.weekKey, idx2, true) else null
        println("QA again formula=$again offset=$override")
        println("QA next week formula=${result.report.changes.map {it.rule}} allowed=${calories.kcalChangeAllowed()} state=${calSource.state} verdict=${result.report.verdict}")
    }
