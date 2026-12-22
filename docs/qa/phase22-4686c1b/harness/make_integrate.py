from pathlib import Path
for x in Path('audit').glob('*.inc'):
 path=next(Path('t/data').glob('*/'+x.stem+'.kt'))
 s=path.read_text()
 prefix=s[:s.index('class '+x.stem+' {')]
 prefix=prefix[:prefix.index('class InMemoryCheckInDataSource')] if 'class InMemoryCheckInDataSource' in prefix else prefix
 start=s[s.index('class '+x.stem+' {'):].split('    @Test fun')[0].replace('class '+x.stem+' {','class QA'+x.stem+' {')
 if x.stem=='CheckInServiceTest':
  start+=s[s.index('    private fun dailyWeights('):s.index('    @Test fun `aktywny adaptacyjny')]
 (Path('tmp/integrate')/('QA'+x.stem+'.kt')).write_text(prefix+start+x.read_text()+'\n}\n')
p=Path('tmp/integrate/QARecipeProposalTest.kt')
p.write_text(p.read_text().replace('RecipeImportService(null, ExecutorIngredientMatcher({ val e = Kit.Env(Kit.FakeCatalog(all.toMutableList()), exclusions = exclusions); e.executor to e.drafts }, { all }))','RecipeImportService(null, com.bioos.data.dishes.StrictIngredientMatcher({ com.bioos.domain.ingredients.IngredientRecognizer(com.bioos.domain.ingredients.PolishMorphology(emptyMap())).index(all) }, null, {it}, {_,_ -> null}, {exclusions}))'))
