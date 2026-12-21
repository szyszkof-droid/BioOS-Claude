    @Test fun qaFullRecipeLog() = runBlocking {
        val env=Env()
        val x=env.write(steps=(1..18).map{"Krok $it"},ings=listOf(RecipeIngredient(1,"Twaróg",250.0),RecipeIngredient(2,"Pestki",20.0))).copy(pieces=null,portions=4)
        val saved=env.recipes.save(x) as RecipeSaveResult.Saved
        val edit=env.recipes.save(x.copy(name="Przepis po edycji",ingredients=listOf(x.ingredients.first().copy(grams=300.0),x.ingredients.last())),saved.id)
        val snap=env.recipes.snapshot(saved.id)!!
        val control=com.bioos.domain.cooking.CookingController(snap)
        repeat(17){control.handle(com.bioos.domain.cooking.CookingCommand.Next)}
        control.handle(com.bioos.domain.cooking.CookingCommand.ScalePortions(8))
        val dish=env.recipes.madeDish(saved.id,RecipeYield(weightG=400.0,count=4)) as SaveDishResult.Saved
        val meal=env.dishService.logPortion(dish.id,PortionSpec.Portions(2.0),null) as LogMealResult.Logged
        println("QA recipe id=$edit saved=${env.rstore.rows.size} step=${control.stepIndex+1} cook=${control.ingredients().map{it.grams}} original=${snap.ingredients.map{it.grams}} kcal=${dish.calculation.totals.macros.kcal} meal=${meal.entry.grams}g ${meal.entry.kcal}kcal log=${meal.logId}")
    }
    @Test fun qaSaveRouting() = runBlocking {
        val env=Env()
        val f=com.bioos.data.kitchen.QARecipeProposalTest().wiring(env.products.rows.values.toList(),env.dishService)
        println("QA route result=$f saved_dishes=${env.dishes.rows.size} recipes=${env.recipes.cards().first().size}")
    }
