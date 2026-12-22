#!/usr/bin/env bash
# Build the isolated JVM subset in a new directory without changing the source checkout.
set -euo pipefail
export LC_ALL=C.UTF-8
export TZ=Europe/Warsaw
if [[ $# != 2 ]]; then
    echo "Usage: bash run.sh /path/to/BioOS-Claude /path/to/jars" >&2
    exit 2
fi
base=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$1" && pwd)
jars=$(cd "$2" && pwd)
test -d "$repo/app/src/main/java/com/bioos"
result=$(mktemp -d)
echo "Output directory $result"
(cd "$jars" && sha256sum --check "$base/jars.sha256")
cd "$result"
cp -R "$base"/{audit,compile,dom.lst,test1.lst,test2.lst,prepare.py,run_int,runner,junit,make_integrate.py,create_acceptance.py} .
mkdir -p tmp/integrate tmp/comparison ext out/{dom,ext,test,next,qa,debug,red}
ln -s "$repo" snap
ln -s "$repo/app/src/main/java/com/bioos" s
ln -s "$repo/app/src/test/java/com/bioos" t
ln -s "$jars" lib
sed '3d;107,130d' s/domain/nutrition/AiMenuIngredients.kt >tmp/PartialMenu.kt
sed -n '1p;5,9p' s/core/config/UserProfileConfig.kt >tmp/AiProvider.kt
sed -n '1p;45,188p;583,$p' s/ui/dishes/RecipeForm.kt >tmp/RecipeForm.kt
sed -n '1p;/^import .*\.DraftStore/p;/^import .*\.KitchenDraft/p;/^class RepoDraftStore/,/^}/p' s/data/kitchen/KitchenAdapters.kt >tmp/RepoDraftStore.kt
python3 prepare.py
echo "Compiling Kotlin"
bash compile @dom.lst -d out/dom
bash compile @ext.lst -d out/ext
bash compile @test1.lst -d out/test
bash compile @test2.lst -d out/next
function record_junit_suite {
  local name=$1
  shift
  local code=0
  "$@" > "tmp/$name" 2>&1 || code=$?
  tail -n 3 "tmp/$name"
  if ! grep -Eq '^OK \([0-9]+ tests?\)|^Tests run: [0-9]+,  Failures:' "tmp/$name"; then
    echo "Unexpected JVM or JUnit error, see tmp/$name" >&2
    exit 2
  fi
  echo "$name exit=$code" >> tmp/status.txt
}
record_junit_suite results1 bash junit out/test
record_junit_suite gpt bash junit out/next
bash run_int
bash tmp/compiler audit/Probes.kt audit/Assets.kt audit/Food.kt -d out/qa
bash runner qa.ProbesKt >tmp/qa1
bash runner qa.FoodKt >tmp/food
bash runner qa.AssetsKt >tmp/assets
python3 create_acceptance.py
bash tmp/compiler audit/*RegressionTest.kt tmp/acceptance/*.kt -d out/red
record_junit_suite red java -cp 'lib/*:out/dom:out/ext:out/test:out/next:out/qa:out/red' org.junit.runner.JUnitCore qa.BioOsRegressionTest qa.ExtraRegressionTest com.bioos.data.checkin.AuditCheckInServiceTest com.bioos.data.kitchen.AuditRecipeProposalTest
sed 's/"gpt"/"debug"/' ext/BuildConfig.kt >tmp/comparison/BuildConfig.kt
sed 's@ext/BuildConfig.kt@tmp/comparison/BuildConfig.kt@' ext.lst >debug.lst
bash compile @debug.lst -d out/debug
sed 's@out/ext:@out/debug:@' junit >tmp/junitD
record_junit_suite debug bash tmp/junitD out/next
cat tmp/status.txt
echo "Finished. Inspect failure counts and results in $result/tmp"
if grep -q 'exit=[1-9]' tmp/status.txt; then exit 1; fi
