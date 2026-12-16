#!/bin/bash
# Levanta la Central viva (ArnesVivoTest) en segundo plano y espera a que escuche.
S=/tmp/claude-0/s/972389991759/scratchpad
rm -f $S/arnes.stop $S/arnes.json
cp $S/arnes/ArnesVivoTest.kt /home/user/umbral-central/app/src/test/java/com/jfedele/central/
cd /home/user/umbral-central
nohup bash ./gradlew :app:testDebugUnitTest --tests '*ArnesVivoTest*' --rerun --console=plain --max-workers=2 > $S/arnes-run.log 2>&1 &
for i in $(seq 1 120); do [ -f $S/arnes.json ] && curl -s -m 2 http://127.0.0.1:48813/api/v1/sesion >/dev/null && echo listo && exit 0; sleep 2; done
echo "no arrancó"; tail -20 $S/arnes-run.log; exit 1
