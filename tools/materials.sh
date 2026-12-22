#!/bin/bash
# Fabrique les matieres de la maquette 3D sur l'emulateur branche, puis les range dans assets.
# Usage : ADB="adb -s emulator-5580" bash tools/materials.sh   (applications debug et androidTest deja installees)
set -e
export MSYS_NO_PATHCONV=1
P=com.demalet.minitransport
${ADB:-adb} shell am instrument -w -e class $P.MaterialTest $P.test/androidx.test.runner.AndroidJUnitRunner
mkdir -p app/src/main/assets
for m in solid land clear water; do ${ADB:-adb} exec-out run-as $P cat files/$m.filamat > app/src/main/assets/$m.filamat; done
ls -l app/src/main/assets
