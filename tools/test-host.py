#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Run the app's real JVM unit tests without touching a device or the shared Soong out."""
from pathlib import Path
import os,re,subprocess,tempfile
repo=Path(__file__).resolve().parents[1]
top=Path(os.environ.get('ANDROID_BUILD_TOP',str(repo.parents[2])))
name=repo.name
jdk=top/'prebuilts/jdk/jdk21/linux-x86'
kotlin=top/'external/kotlinc'
dev=Path(os.environ.get('SMARTISCAN_DEV_ROOT','/SSD/smartiscan-dev'))
cp=[dev/'tools/gradle-8.11.1/lib/junit-4.13.2.jar',dev/'tools/gradle-8.11.1/lib/hamcrest-core-1.3.jar',kotlin/'lib/kotlin-stdlib.jar',dev/'sdk/current/system/android.jar']
tests=list((repo/'unitTests').rglob('*.kt'))
sources=[]
if name=='Launcher3':
 sources=[repo/'quickstep/src/org/smartiscan/recents/SmartiscanTaskLockRules.kt']
elif name=='SmartiscanLauncher':
 sources=[repo/'src/org/smartiscan/launcher/badge/BadgeCounts.kt']
 for f in ['CardData','CardModel','MagicFlowPrefs','MagicFlowScheduler','QueryToken']:
  sources.append(repo/f'src/org/smartiscan/launcher/magicflow/{f}.kt')
elif name in ['SmartiscanNotes','SmartiscanMms','SmartiscanClock']:
 base=repo/('app/src' if name=='SmartiscanMms' else 'src')
 sources=[p for p in base.rglob('*.kt') if p.name in ['BackupWire.kt','Json.kt','NotesBackupSchema.kt','BackupTokenRegistry.kt','SmsBackupSchema.kt','ClockBackupSchema.kt']]
 if name=='SmartiscanNotes':sources.extend([repo/'src/org/smartiscan/notes/NotesContract.kt',repo/'src/org/smartiscan/notes/model/ImageTag.kt'])
combined=top/f'out/soong/.intermediates/packages/apps/{name}/{name}/android_common/combined/{name}.jar'
friends=[]
if name=='SmartiscanNotes':
 assert combined.is_file(),f'Build {name} through build.sh first'
 cp.insert(0,combined);friends=['-Xfriend-paths='+str(combined)]
if not tests: print(name+': NO-SOURCE');raise SystemExit()
for p in cp:assert p.exists(),p
classes=[]
for f in tests:
 text=f.read_text();pkg=re.search(r'^package\s+(\S+)',text,re.M).group(1)
 classes.extend(pkg+'.'+n for n in re.findall(r'^class\s+(\w+)',text,re.M))
env=os.environ.copy();env['JAVA_HOME']=str(jdk)
with tempfile.TemporaryDirectory(prefix='w1-4-'+name+'-') as folder:
 jar=Path(folder)/'tests.jar'
 command=[str(kotlin/'bin/kotlinc'),'-Werror','-jvm-target','17','-classpath',':'.join(map(str,cp)),*friends,*map(str,sources+tests),'-d',str(jar)]
 subprocess.run(command,env=env,check=True)
 subprocess.run([str(jdk/'bin/java'),'-cp',':'.join(map(str,[jar]+cp)),'org.junit.runner.JUnitCore',*classes],env=env,check=True)
