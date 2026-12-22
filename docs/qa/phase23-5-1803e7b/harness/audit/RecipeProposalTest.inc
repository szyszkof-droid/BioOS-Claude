    private fun qaCatalog() = all + listOf("Ryż","Makaron","Cebula","Pierś z kurczaka","Jajko","Pomidor","Czosnek","Serek wiejski 5%","Mleko 3,2%","Ser żółty","Szynka","Szpinak","Wołowina mielona 10%","Twaróg","Chleb żytni","Awokado","Oliwa").mapIndexed { i,name ->
        val aliases = listOf("ryżu","makaronu","cebulę","kurczak","jajka","pomidorów","czosnku","serek wiejski 5% tłuszczu","mleka 3,2%","sera żółtego","szynki","szpinaku","wołowiny mielonej 10% tłuszczu","twarogu","chleba żytniego","awokado","oliwy")
        Kit.product(300L+i,name,n=Nutrients100(120.0,12.0,4.0,9.0),aliases=listOf(aliases[i]) + (if (i==3) listOf("piersi z kurczaka","kurczaka") else emptyList()),
            piece=mapOf(4 to 55.0,6 to 50.0,13 to 250.0,14 to 600.0,15 to 180.0)[i]).copy(densityGPerMl=mapOf(8 to 1.03,16 to 0.91)[i])
    }
    @Test fun qaKitchenRoutes() = runBlocking {
        val obiad="zaproponuj szybki obiad z 200 g kurczaka i 100 g ryżu"
        val kolacja="wymyśl lekką kolację białkową bez laktozy do 15 minut"
        val mixed="100 g ryżu i 2 jajka, daj przepis"
        val raw="""{"name":"Obiad","servings":2,"time_min":35,"ingredients":[{"name":"ryż","amount":100,"unit":"g"},{"name":"kurkuma"},{"name":"tymianek"},{"name":"pieprz ziołowy"}],"steps":["Ugotuj ryż.","Dopraw do smaku."]}"""
        for((i,req) in listOf(obiad,kolacja,mixed,obiad,obiad,kolacja,obiad,obiad,obiad).withIndex()){
            val w=World(qaCatalog())
            val id=w.conversation()
            val c=w.controller(id)
            val payload=when(i){
                4->raw.replace("kurkuma","pierś z kurczaka")
                5->oatmeal.replace("time_min\":15","time_min\":35")
                8->raw.replace("kurkuma","filet z dorsza")
                6->raw.replace("kurkuma\"","kurkuma\",\"unit\":\"do smaku\"")
                else->raw
            }
            if(i==7)w.llm.fail() else w.llm.reply(payload)
            c.send(req,askAi=i!=3)
            c.join()
            val before=w.repo().draft(id)
            val v=c.state.value.proposal
            val save=if(v!=null)c.saveProposalAsRecipe() else "-"
            val add=if(v!=null)c.addProposalToDraft() else false
            println("QA ask $i llm=${w.llm.calls.size} mode=${w.llm.calls.firstOrNull()?.first?.contains(RecipeProposalPrompts.MARKER)} err=${c.state.value.error?.kind} before=${before.ingredients.map{it.name}} proposal=${v?.proposal?.name}/${v?.proposal?.minutes} ready=${v?.allReady} skipped=${v?.skippedSeasonings} saved=${w.saved.size} message=$save add=$add draft=${w.repo().draft(id).ingredients.map{it.name to it.grams}}")
        }
    }
    @Test fun qaKitchenActions() = runBlocking {
        for((i,t) in listOf(
         "dwieście pięćdziesiąt gramów piersi z kurczaka i półtorej szklanki ryżu",
         "kurczak 200 g ryż 100 g oliwa 15 ml",
         "200 ml mleka 3,2% i serek wiejski 5% tłuszczu i 2 plastry sera żółtego",
         "dwa banany dwa jajka i pół kostki twarogu",
         "25 dkg wołowiny mielonej 10% tłuszczu, 3 ząbki czosnku, puszka pomidorów, garść szpinaku, sól i pieprz do smaku, piecz 25 minut w 180 stopniach",
         "1 kromka chleba żytniego, pół awokado, szczypta soli",
         "200 g ryżu, nie, jednak 150 g",
         "100 g ryżu i 2 jajka, daj przepis",
         "3 plastry szynki i 200 ml mleka 2%",
         "3 ząbki czosnku","puszka pomidorów","zwiększ porcje ×2").withIndex()){
            val w=World(qaCatalog())
            val id=w.conversation()
            val b=w.brain()
            val r=b.dictate(id,t)
            println("QA dict ${i+1} action=${r.actions.map{it.status}} ignored=${r.ignored} draft=${w.repo().draft(id).ingredients.map{it.name to it.grams}} net=${w.llm.calls.size}")
        }
        val w=World(qaCatalog())
        val id=w.conversation()
        val b=w.brain()
        val c=w.controller(id,b)
        w.llm.fail()
        for(t in listOf("100 g ryżu i 50 g cebuli","zamień ryż na makaron","usuń cebulę","zwiększ porcje ×2")){
           c.send(t)
           c.join()
           println("QA edit $t net=${w.llm.calls.size} draft=${w.repo().draft(id).ingredients.map{it.name to it.grams}}")
        }
        val id2=w.conversation()
        val ex=b.session(id2).executor
        ex.execute(com.bioos.domain.kitchen.ToolCall.SetDraft("Obiad",400.0,2))
        b.dictate(id2,"100 g ryżu")
        val scale=ex.execute(com.bioos.domain.kitchen.ToolCall.ScalePortions(4))
        println("QA scale $scale after=${w.repo().draft(id2)}")
    }
    suspend fun wiring(rows: List<ProductData>,service: DishService): String {
        val w=World(rows)
        val id=w.conversation()
        val brain=w.brain()
        val c=KitchenChatController(id,brain,w.repo(),{emptyList()},{com.bioos.data.products.LookupResult.Failed("atrapa")},w.scope,
            recipeSaver={spec->service.saveDish(spec)})
        val raw="""{"name":"Kolacja","servings":2,"time_min":5,"ingredients":[{"name":"Twaróg","amount":250,"unit":"g"},{"name":"Pestki słonecznika","amount":20,"unit":"g"}],"steps":["Wymieszaj.","Podaj."]}"""
        w.llm.reply(raw)
        c.send("zaproponuj kolację",askAi=true)
        c.join()
        val proposal=c.saveProposalAsRecipe()
        val added=c.addProposalToDraft()
        val manual=c.saveAsRecipe("Kolacja 2","Wymieszaj.\nPodaj.","5","2")
        return "errorProposal=$proposal add=$added errorManual=$manual"
    }
