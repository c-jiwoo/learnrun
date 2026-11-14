// GitLab webhook(dev 대상 MR 생성·갱신, dev push)을 받아 바뀐 모듈만 빌드한다. Jenkins 설정은 infra/jenkins.
// dev 대상 MR은 소스 브랜치에 최신 dev를 합친 결과로 빌드한다.
// 이 파일은 항상 dev의 것을 쓴다(infra/jenkins/casc/casc.yaml). 코드는 아래 '체크아웃'에서 MR 소스 브랜치나 dev를 받는다.
// - android/ 변경: Android lint·ktlint·단위 테스트·:app·:wear assemble
// - server/ 변경: 서버 spotlessCheck·test(Testcontainers)
// - web/ 변경: pnpm install --frozen-lockfile·lint·typecheck·format:check·build(배포는 하지 않는다. 어드민 웹은 infra/admin-web)
// - shared/ 변경: android·server, Jenkinsfile 변경이나 비교 기준을 못 찾으면: 셋 다
// - dev push: 위에 더해 서버는 개발 서버에 배포하고, 앱은 APK를 artifact로 남긴다.
// - 같은 조합(MR은 소스 커밋+dev 커밋, dev push는 dev 커밋)이 이미 성공했으면 빌드를 건너뛴다.
//   dev push는 마지막으로 성공한 dev 커밋부터 지금까지 바뀐 것을 보므로, 중간 빌드를 건너뛰어도 변경이 빠지지 않는다.
import groovy.json.JsonOutput

// 아래 함수에서도 읽으므로 script 전역(@Field)으로 둔다.
@groovy.transform.Field boolean runAndroid = false
@groovy.transform.Field boolean runServer = false
@groovy.transform.Field boolean runWeb = false
@groovy.transform.Field boolean isDevPush = false
@groovy.transform.Field boolean skipBuild = false
// 성공한 빌드 조합을 남기는 곳. 키는 MR이면 mr-<iid>, dev push면 dev.
@groovy.transform.Field String builtFile = ''
@groovy.transform.Field String builtValue = ''
// 실패한 단계 이름. MR 실패 댓글에 쓴다.
@groovy.transform.Field List failedStages = []
// 검사할 Android 모듈. null이면 전체를 검사한다(androidScope).
@groovy.transform.Field List androidModules = null
// Mattermost 알림에 쓰는 MR 작성자. 트리거한 사람(`/jenkins`를 단 사람)과 다를 수 있어 GitLab에서 직접 읽는다.
@groovy.transform.Field String mrAuthor = ''

// 모듈마다 그 모듈을 쓰는 모듈 목록. 각 build.gradle.kts의 project(":...")를 읽는다(test 의존 포함).
def androidUsers() {
    def out = sh(returnStdout: true, script: '''cd android && grep -oE 'project\\(":[^"]+"\\)' */build.gradle.kts */*/build.gradle.kts || true''').trim()
    def users = [:]
    for (line in out.split('\n')) {
        def i = line.indexOf('/build.gradle.kts:')
        if (i < 0) {
            continue
        }
        def user = ':' + line.substring(0, i).replace('/', ':')
        def dep = line.substring(line.indexOf('"') + 1, line.lastIndexOf('"'))
        if (dep == user) {
            continue
        }
        if (!users.containsKey(dep)) {
            users[dep] = []
        }
        if (!users[dep].contains(user)) {
            users[dep] << user
        }
    }
    return users
}

// MR이 android 모듈의 src만 바꿨으면 그 모듈과, 그 모듈을 (간접으로라도) 쓰는 모듈만 검사한다.
// 예: :core:data는 :app·:wear만 쓰고, feature는 :app만 쓴다. :core:domain·:core:fixtures는 거의 모든 모듈이 써서 전체를 검사한다.
// 빌드 설정·lockfile·shared·Jenkinsfile을 건드리면 전체를 검사한다.
def androidScope(List paths) {
    if (!isMr()) {
        return null
    }
    def mods = []
    for (p in paths) {
        if (p.startsWith('shared/') || p == 'Jenkinsfile') {
            return null
        }
        if (!p.startsWith('android/')) {
            continue
        }
        def parts = p.split('/')
        String mod = null
        if (parts.length > 3 && ['feature', 'core'].contains(parts[1]) && parts[3] == 'src') {
            mod = ':' + parts[1] + ':' + parts[2]
        } else if (parts.length > 2 && ['app', 'wear', 'prototype'].contains(parts[1]) && parts[2] == 'src') {
            mod = ':' + parts[1]
        }
        if (mod == null) {
            return null
        }
        if (!mods.contains(mod)) {
            mods << mod
        }
    }
    def users = androidUsers()
    def i = 0
    while (i < mods.size()) {
        for (u in (users[mods[i]] ?: [])) {
            if (!mods.contains(u)) {
                mods << u
            }
        }
        i++
    }
    if (mods.contains(':core:domain') || mods.contains(':core:fixtures')) {
        return null
    }
    // benchmark는 전체 검사에서도 돌리지 않는다.
    mods.remove(':benchmark')
    return mods
}

// 실행 작업과 JUnit 수집 경로를 같은 목록에서 만든다. 전체 검사도 현재 포함된 모듈만 보고 이전 모듈·변형은 제외한다.
def androidTestTasks(List mods) {
    def modules = mods
    if (modules == null) {
        def settings = readFile('android/settings.gradle.kts')
        modules = (settings =~ /"(:[\w:-]+)"/).collect { match -> match[1] }
        if (!modules) {
            error 'Android 모듈 목록을 읽지 못해 테스트 범위를 정할 수 없다.'
        }
    }
    modules.findAll { ![':benchmark', ':core:simulator'].contains(it) }.unique().collect { module ->
        if ([':core:domain', ':core:fixtures'].contains(module)) {
            return "${module}:test".toString()
        }
        def variant = [':app', ':wear', ':core:data'].contains(module) ? 'FakeDebug' : 'Debug'
        "${module}:test${variant}UnitTest".toString()
    }
}

def androidTestResults(List mods) {
    androidTestTasks(mods).collect { task ->
        def parts = task.tokenize(':')
        def testTask = parts.remove(parts.size() - 1)
        "android/${parts.join('/')}/build/test-results/${testTask}/TEST-*.xml"
    }.join(',')
}

def publishAndroidTests() {
    def results = androidTestResults(androidModules)
    if (results) {
        junit allowEmptyResults: true, testResults: results
    }
}

// Android 검사를 가벼운 것부터 단계별 Gradle 실행으로 나눈다. 한 번에 돌리면 lint·Robolectric 테스트·컴파일이 겹쳐
// 메모리 피크가 커진다. lint는 변형 하나(flavor가 있으면 fakeDebug)만 본다.
def androidPhases(List mods) {
    if (mods == null) {
        return [
            ['코드 스타일', 'ktlintCheck checkCoachPhrases'],
            ['단위 테스트', androidTestTasks(null).join(' ')],
            ['lint', 'lintFakeDebug lintDebug :core:domain:lintJvm :core:fixtures:lintJvm :core:simulator:lintJvm'],
            // src/debug는 fake·server가 같이 쓰는데 MR에서 serverDebug를 안 돌리면 dev push에서야 깨진다(S15P31E104-491).
            ['APK', ':app:assembleFakeDebug :wear:assembleFakeDebug :app:compileServerDebugKotlin'],
        ]
    }
    def style = []
    def tests = androidTestTasks(mods)
    def lint = []
    def apk = []
    for (m in mods) {
        style << "${m}:ktlintCheck"
        if (m == ':core:simulator') {
            // JVM 모듈. 전체 검사와 같이 lint만 돌린다.
            lint << "${m}:lintJvm"
            continue
        }
        def variant = [':app', ':wear', ':core:data'].contains(m) ? 'FakeDebug' : 'Debug'
        lint << "${m}:lint${variant}"
        if (m == ':app' || m == ':wear') {
            apk << "${m}:assembleFakeDebug"
        }
        if (m == ':app') {
            apk << ':app:compileServerDebugKotlin'
        }
    }
    def phases = [['코드 스타일', style.join(' ') + ' checkCoachPhrases']]
    if (tests) {
        phases << ['단위 테스트', tests.join(' ')]
    }
    phases << ['lint', lint.join(' ')]
    if (apk) {
        phases << ['APK', apk.join(' ')]
    }
    return phases
}

// 노트북 agent(라벨 android)가 붙어 있는지 본다. 20초 안에 executor를 못 받으면 없는 것으로 보고 EC2에서 빌드한다.
def androidAgentReady() {
    try {
        timeout(time: 20, unit: 'SECONDS') {
            node('android') {
                echo "Android는 ${env.NODE_NAME}에서 빌드한다."
            }
        }
        return true
    } catch (e) {
        echo '노트북 agent가 없어 EC2에서 Android를 빌드한다.'
        return false
    }
}

// agent workspace에 이 빌드와 같은 소스를 만든다. MR이면 컨트롤러가 합친 것과 같은 대상 커밋을 합친다.
def checkoutForAndroid() {
    checkout([$class: 'GitSCM',
        branches: [[name: env.GIT_COMMIT]],
        userRemoteConfigs: [[name: 'origin', url: 'https://lab.ssafy.com/s15-final/S15P31E104.git',
                             credentialsId: 'gitlab-clone', refspec: '+refs/heads/*:refs/remotes/origin/*']]])
    if (isMr() && env.TARGET_SHA) {
        sh "git -c user.name=jenkins -c user.email=jenkins@localhost merge --no-edit --no-ff ${env.TARGET_SHA}"
    }
}

// Android 검사 단계를 차례로 돈다. 출력은 실패 댓글(commentFailure)에 쓰려고 build-android.log에도 남긴다.
// dev push로 artifact에 남기는 APK에만 카카오맵 키를 넣는다. MR 검사(테스트·lint)는 키 없이 통과한다.
// 키는 Groovy가 아니라 bash가 펼친다. sh는 #!/bin/bash로 시작해 -x가 없으므로 키가 든 명령줄이 콘솔이나 build-android.log에 찍히지 않는다.
def androidBuild(String gradleArgs) {
    sh 'rm -f build-android.log'
    if (isDevPush) {
        // collectApk가 이번 빌드에서 만든 fake APK를 고르는 기준 시각이다.
        sh 'rm -rf apk-out && touch .android-start'
    }
    def kakaoArgs = '-Plearnrun.kakaoMapEnabled=true "-Plearnrun.kakaoNativeAppKey=$KAKAO_NATIVE_APP_KEY"'
    // 전체 검사의 모듈 목록은 워크스페이스 기준 android/settings.gradle.kts에서 읽으므로 dir('android')에 들어가기 전에 만든다.
    def phases = androidPhases(androidModules)
    dir('android') {
        for (phase in phases) {
            def kakao = isDevPush && phase[0] == 'APK'
            def cmd = """#!/bin/bash
                set -eo pipefail
                echo "== Android ${phase[0]}" | tee -a ../build-android.log
                ./gradlew ${gradleArgs} ${kakao ? kakaoArgs : ''} ${phase[1]} 2>&1 | tee -a ../build-android.log
            """
            if (kakao) {
                withKakaoMapKey { sh cmd }
            } else {
                sh cmd
            }
        }
        if (isDevPush) {
            withKakaoMapKey {
                sh """#!/bin/bash
                    set -eo pipefail
                    ./gradlew ${gradleArgs} ${kakaoArgs} :app:assembleServerDebug :wear:assembleServerDebug
                """
            }
        }
    }
    if (isDevPush) {
        archiveArtifacts artifacts: 'android/app/build/outputs/apk/**/*.apk, android/wear/build/outputs/apk/**/*.apk', fingerprint: true
        collectApk()
        // 노트북 agent에서 빌드했으면 controller가 publishApk로 올릴 수 있게 넘긴다.
        stash name: 'apk', includes: 'apk-out/*', allowEmpty: true
    }
}

// 올릴 APK를 apk-out/에 공개 이름으로 모은다. 빌드한 곳(노트북 agent 또는 EC2)에서 부른다.
// server APK는 dev push마다 assemble하므로, 다시 만들었든 up-to-date든 지금 소스와 맞다. 그래서 시각과 상관없이 모은다.
// fake APK는 그 모듈이 범위에 들 때만 만든다. 출력 폴더에 예전 빌드의 것이 남아 있을 수 있어 .android-start보다 새것만 모은다.
def collectApk() {
    sh '''#!/bin/bash
        set -eo pipefail
        mkdir -p apk-out
        pick() {
            local f
            f=$(find "$1" -maxdepth 1 -name '*.apk' $3 2>/dev/null | head -1 || true)
            if [ -n "$f" ]; then cp "$f" "apk-out/$2"; fi
        }
        pick android/app/build/outputs/apk/server/debug learnrun-app.apk
        pick android/wear/build/outputs/apk/server/debug learnrun-wear.apk
        pick android/app/build/outputs/apk/fake/debug learnrun-app-fake.apk '-newer .android-start'
        pick android/wear/build/outputs/apk/fake/debug learnrun-wear-fake.apk '-newer .android-start'
        ls -l apk-out
    '''
}

// apk-out/의 APK를 호스트 /srv/learnrun/apk(컨테이너 /srv/learnrun-apk)에 올린다. nginx가 https://learn-run.run/download/로
// 공개한다(infra/README.md). 빌드마다 번호 폴더를 만들고 latest 링크를 바꿔, 받는 도중에 파일이 바뀌지 않게 한다.
// 이번 빌드에 없는 APK(범위 밖이라 만들지 않은 fake)는 이전 latest에서 이어 받는다. controller에서 부른다.
def publishApk() {
    sh '''#!/bin/bash
        set -eo pipefail
        root=/srv/learnrun-apk
        dir="$root/builds/$BUILD_NUMBER"
        if [ ! -f apk-out/learnrun-app.apk ]; then
            echo "올릴 APK가 없다."
            exit 1
        fi
        rm -rf "$dir" && mkdir -p "$dir"
        cp apk-out/*.apk "$dir/"
        carried=""
        if [ -d "$root/latest/" ]; then
            for f in "$root"/latest/*.apk; do
                [ -e "$f" ] || continue
                n=$(basename "$f")
                if [ ! -e "$dir/$n" ]; then cp "$f" "$dir/$n" && carried="$carried $n"; fi
            done
        fi
        {
            printf 'build #%s\ncommit %s\nbuilt %s\n' "$BUILD_NUMBER" "$GIT_COMMIT" "$(TZ=Asia/Seoul date '+%Y-%m-%d %H:%M KST')"
            if [ -n "$carried" ]; then printf 'from previous build:%s\n' "$carried"; fi
        } > "$dir/build.txt"
        chmod -R a+rX "$dir"
        ln -sfn "builds/$BUILD_NUMBER" "$root/latest.new" && mv -T "$root/latest.new" "$root/latest"
        # 빌드 번호 이름의 폴더만 정리한다. 최근 5개를 남긴다.
        find "$root/builds" -mindepth 1 -maxdepth 1 -type d -regex '.*/[0-9]+' -printf '%f\n' | sort -n | head -n -5 \
            | while read -r old; do rm -rf "${root:?}/builds/$old"; done
        ls -l "$dir"
    '''
}

// 키가 비면 지도가 단색인 APK가 조용히 나오므로 빌드를 실패시킨다. androidBuild의 dir('android') 안에서 부른다.
def withKakaoMapKey(Closure body) {
    withCredentials([string(credentialsId: 'kakao-native-app-key', variable: 'KAKAO_NATIVE_APP_KEY')]) {
        sh '''#!/bin/bash
            [ -n "$KAKAO_NATIVE_APP_KEY" ] && exit 0
            echo "kakao-native-app-key가 비어 있다. 서버 jenkins.env의 KAKAO_NATIVE_APP_KEY를 확인한다." | tee -a ../build-android.log
            exit 1
        '''
        body()
    }
}

def readBuilt(String file) {
    return sh(script: "cat '${file}' 2>/dev/null || true", returnStdout: true).trim()
}

// MR 빌드인지는 이벤트 종류가 아니라 MR 번호로 본다. MR 댓글(/jenkins)로 건 빌드는 gitlabActionType이 NOTE로 온다.
def isMr() {
    return env.gitlabMergeRequestIid && env.gitlabTargetBranch
}

def changedFiles() {
    if (isMr()) {
        def target = env.gitlabTargetBranch
        // 체크아웃이 이미 모든 브랜치를 origin/*로 받아 둔다(인증은 체크아웃 단계에만 있다).
        def targetSha = sh(script: "git rev-parse origin/${target}", returnStdout: true).trim()
        builtFile = "/var/jenkins_home/learnrun-built/mr-${env.gitlabMergeRequestIid}"
        builtValue = "${env.GIT_COMMIT} ${targetSha}"
        // Android를 노트북 agent에서 빌드할 때 같은 대상 커밋을 합친다.
        env.TARGET_SHA = targetSha
        if (readBuilt(builtFile) == builtValue) {
            skipBuild = true
            return ''
        }
        def files = sh(script: "git diff --name-only origin/${target}...HEAD", returnStdout: true).trim()
        // 최신 대상 브랜치를 workspace 안에서만 합친다(push하지 않는다).
        sh "git -c user.name=jenkins -c user.email=jenkins@localhost merge --no-edit --no-ff origin/${target}"
        return files
    }
    builtFile = '/var/jenkins_home/learnrun-built/dev'
    builtValue = env.GIT_COMMIT
    def lastBuilt = readBuilt(builtFile)
    if (lastBuilt == builtValue) {
        skipBuild = true
        return ''
    }
    // 마지막으로 성공한 dev 커밋이 있으면 거기서부터 본다. 중간 dev 빌드를 건너뛰어도 변경이 빠지지 않는다.
    if (lastBuilt && sh(script: "git merge-base --is-ancestor ${lastBuilt} HEAD", returnStatus: true) == 0) {
        return sh(script: "git diff --name-only ${lastBuilt} HEAD", returnStdout: true).trim()
    }
    def before = env.gitlabBefore ?: ''
    if (before && !(before ==~ /0+/) && sh(script: "git cat-file -e ${before}^{commit}", returnStatus: true) == 0) {
        return sh(script: "git diff --name-only ${before} HEAD", returnStdout: true).trim()
    }
    return null
}

// gitlab-plugin은 webhook 이벤트에 담긴 커밋에 상태를 붙인다. 이벤트와 체크아웃 사이에 push가 있으면 실제로 빌드한
// 커밋과 달라져 MR 최신 커밋에 결과가 안 붙으므로, 빌드한 커밋(GIT_COMMIT)에 직접 붙인다.
def postStatus(String state) {
    if (!env.GIT_COMMIT) {
        return
    }
    withCredentials([usernamePassword(credentialsId: 'gitlab-clone', usernameVariable: 'GL_USER', passwordVariable: 'GL_TOKEN')]) {
        // GitLab이 잠깐 502를 내도 결과가 빠지지 않게 다시 시도한다(2026-10-23 장애 때 #62 성공이 전송되지 않았다).
        sh """curl -fsS -o /dev/null --retry 5 --retry-delay 10 --retry-all-errors -X POST -H "PRIVATE-TOKEN: \$GL_TOKEN" \\
            --data-urlencode name=jenkins/build --data-urlencode state=${state} --data-urlencode "target_url=\${BUILD_URL}stages/" \\
            "https://lab.ssafy.com/api/v4/projects/1457745/statuses/\$GIT_COMMIT" || true"""
    }
}

// MR 빌드가 실패하면 실패한 단계·테스트·오류 요약을 MR 댓글로 남긴다. Gradle 출력은 각 단계가 build-*.log로 남긴다.
def commentFailure(String result) {
    if (!isMr()) {
        return
    }
    def summary = sh(returnStdout: true, script: '''
        for f in build-android.log build-server.log build-web.log; do
            [ -f "$f" ] || continue
            echo "### $(basename "$f" .log | sed 's/build-//')"
            grep -E " > .* FAILED$" "$f" | sed 's/^/- /' | head -10
            grep -A2 "What went wrong" "$f" | grep -vE "What went wrong|^--$|^$" | head -6
            grep -E "^e: file|Lint found [0-9]+ error|ktlint.*(error|violation)|spotless.*violations" "$f" | head -15
            grep -E "error TS[0-9]+|^ +[0-9]+:[0-9]+ +error|^\\[warn\\] |Failed to compile|Type error|ERR_PNPM" "$f" | head -15
        done
    ''').trim()
    def stages = failedStages ? failedStages.join(', ') : '알 수 없음'
    def body = ":x: Jenkins #${env.BUILD_NUMBER} ${result} (실패 단계: ${stages})\n\n" +
        (summary ? "```\n${summary.length() > 3500 ? summary.substring(0, 3500) : summary}\n```\n\n" : '') +
        "단계별 진행: ${env.BUILD_URL}stages/ · 콘솔 로그: ${env.BUILD_URL}console (tailnet)"
    writeFile file: '.mr-note.json', text: JsonOutput.toJson([body: body])
    withCredentials([usernamePassword(credentialsId: 'gitlab-clone', usernameVariable: 'GL_USER', passwordVariable: 'GL_TOKEN')]) {
        sh """curl -fsS -o /dev/null --retry 5 --retry-delay 10 --retry-all-errors -X POST -H "PRIVATE-TOKEN: \$GL_TOKEN" -H "Content-Type: application/json" \\
            --data @.mr-note.json "https://lab.ssafy.com/api/v4/projects/1457745/merge_requests/${env.gitlabMergeRequestIid}/notes" || true"""
    }
}

// MR 작성자 이름. MR이 아니면 push한 사람이다. 조회에 실패해도 알림은 보낸다.
def lookupAuthor() {
    if (mrAuthor) {
        return mrAuthor
    }
    if (!isMr()) {
        mrAuthor = env.gitlabUserName ?: ''
        return mrAuthor
    }
    withCredentials([usernamePassword(credentialsId: 'gitlab-clone', usernameVariable: 'GL_USER', passwordVariable: 'GL_TOKEN')]) {
        mrAuthor = sh(returnStdout: true, script: """curl -fsS -m 10 -H "PRIVATE-TOKEN: \$GL_TOKEN" \\
            "https://lab.ssafy.com/api/v4/projects/1457745/merge_requests/${env.gitlabMergeRequestIid}" | jq -r '.author.name // empty' || true""").trim()
    }
    return mrAuthor
}

// 이 빌드 뒤로 대기열에 남은 learnrun 빌드 목록. 팀원이 자기 MR이 몇 번째인지 알 수 있게 MR 번호·제목·작성자를 붙인다.
// 첫 줄은 건수, 나머지는 목록이다. Jenkins는 Tailscale IP에서만 듣는다(infra/jenkins/compose.yaml).
def queueSummary() {
    try {
        withCredentials([usernamePassword(credentialsId: 'jenkins-api', usernameVariable: 'JK_USER', passwordVariable: 'JK_PASS'),
                         usernamePassword(credentialsId: 'gitlab-clone', usernameVariable: 'GL_USER', passwordVariable: 'GL_TOKEN')]) {
            def out = sh(returnStdout: true, script: '''#!/bin/bash
                Q=$(curl -gfsS -m 10 -u "$JK_USER:$JK_PASS" \
                    "http://100.117.255.125:8081/jenkins/queue/api/json?tree=items[inQueueSince,task[name],actions[causes[shortDescription]]]") || { echo "?"; exit 0; }
                mapfile -t D < <(echo "$Q" | jq -r '[.items[] | select(.task.name == "learnrun")] | sort_by(.inQueueSince) | .[]
                    | ([.actions[]?.causes[]?.shortDescription | select(. != null)] | first) // "?"')
                echo "${#D[@]}"
                re='Merge Request #([0-9]+)'
                i=0
                for d in "${D[@]}"; do
                    i=$((i + 1))
                    if [ $i -gt 8 ]; then echo "- 외 $(( ${#D[@]} - 8 ))건"; break; fi
                    if [[ $d =~ $re ]]; then
                        n=${BASH_REMATCH[1]}
                        info=$(curl -fsS -m 10 -H "PRIVATE-TOKEN: $GL_TOKEN" "https://lab.ssafy.com/api/v4/projects/1457745/merge_requests/$n" \
                            | jq -r '.title + " · " + .author.name' 2>/dev/null)
                        echo "$i. [MR !$n](https://lab.ssafy.com/s15-final/S15P31E104/-/merge_requests/$n) $info"
                    elif [[ $d == *push* ]]; then
                        echo "$i. dev push"
                    else
                        echo "$i. $d"
                    fi
                done
            ''').trim()
            def nl = out.indexOf('\n')
            return [count: nl >= 0 ? out.substring(0, nl) : (out ?: '?'), list: nl >= 0 ? out.substring(nl + 1) : '']
        }
    } catch (e) {
        return [count: '?', list: '']
    }
}

def notifyMattermost(String result) {
    withCredentials([string(credentialsId: 'mattermost-webhook', variable: 'MM_URL')]) {
        if (!env.MM_URL?.trim()) {
            return
        }
        def icon = result == 'SUCCESS' ? ':white_check_mark:' : ':x:'
        // MR은 MR 페이지, push는 커밋 페이지로 바로 갈 수 있게 링크를 단다.
        def project = 'https://lab.ssafy.com/s15-final/S15P31E104'
        def what = isMr()
            ? "[MR !${env.gitlabMergeRequestIid} ${env.gitlabMergeRequestTitle}](${project}/-/merge_requests/${env.gitlabMergeRequestIid})"
            : "${env.gitlabSourceBranch ?: '수동 실행'} push" + (env.GIT_COMMIT ? " [${env.GIT_COMMIT.substring(0, 8)}](${project}/-/commit/${env.GIT_COMMIT})" : '')
        def modules = [runAndroid ? 'android' : null, runServer ? 'server' : null, runWeb ? 'web' : null].findAll { it }.join(', ') ?: '빌드 대상 없음'
        def deployed = isDevPush && runServer ? (result == 'SUCCESS' ? ' / 개발 서버 배포 완료' : ' / 배포 실패 시 이전 버전 유지') : ''
        // 링크는 단계별 진행을 바로 보이는 Pipeline Overview(pipeline-graph-view의 stages)로 보낸다.
        def overview = "[Pipeline Overview #${env.BUILD_NUMBER}](${env.BUILD_URL}stages/)"
        def author = lookupAuthor() ?: '알 수 없음'
        def branches = isMr() ? "`${env.gitlabSourceBranch}` → `${env.gitlabTargetBranch}`" : "`${env.gitlabSourceBranch ?: 'dev'}`"
        def detail = "작성 ${author} · ${branches} · 빌드: ${modules}"
        def payload
        if (result == 'STARTED') {
            def queue = queueSummary()
            def queueText = queue.count == '0' ? '대기열 없음' : "대기열 ${queue.count}건" + (queue.list ? "\n${queue.list}" : '')
            payload = [username: 'Jenkins', text: ":hourglass_flowing_sand: **빌드 시작 #${env.BUILD_NUMBER}**\n${what}\n${detail}\n${overview}\n${queueText}"]
        } else {
            def text = "${icon} **${result} #${env.BUILD_NUMBER}** ${what}${deployed}\n${detail}\n${overview}"
            // 결과별 GIF는 infra/nginx/static/ci/에 있고 공개 nginx가 제공한다.
            def ok = result == 'SUCCESS'
            def attachment = [color: ok ? '#2e7d32' : '#c62828',
                              image_url: "https://k15e104.p.ssafy.io/static/ci/${ok ? 'success' : 'failure'}.gif"]
            payload = [username: 'Jenkins', text: text, attachments: [attachment]]
        }
        writeFile file: '.mattermost.json', text: JsonOutput.toJson(payload)
        sh 'curl -fsS -X POST -H "Content-Type: application/json" --data @.mattermost.json "$MM_URL" > /dev/null || true'
    }
}

pipeline {
    agent any

    options {
        timestamps()
        ansiColor('xterm')
        // 빌드는 한 번에 하나씩 돈다. 서버(15GB)에서 Android 빌드가 겹치면 메모리가 바닥나고, 동시 빌드는 workspace@2 같은
        // 새 작업 폴더를 써서 증분 빌드를 못 한다(2026-10-22 병렬 시험 뒤 되돌림).
        disableConcurrentBuilds()
        timeout(time: 60, unit: 'MINUTES')
        // 기본 checkout은 Jenkinsfile을 읽은 dev를 받으므로 끄고, 빌드할 브랜치를 직접 받는다.
        skipDefaultCheckout()
        gitLabConnection('lab-ssafy')
    }

    environment {
        // 같은 workspace와 Gradle 홈을 계속 써서 바뀐 부분만 다시 빌드한다.
        // Gradle daemon(Android 4GB)이 기본 3시간씩 남아 개발 서버와 메모리를 다투지 않게 10분 쉬면 내린다.
        GRADLE_OPTS = '-Dorg.gradle.caching=true -Dorg.gradle.daemon.idletimeout=600000'
    }

    stages {
        stage('체크아웃') {
            steps {
                script {
                    def scmVars = checkout([$class: 'GitSCM',
                        branches: [[name: "origin/${env.gitlabSourceBranch ?: 'dev'}"]],
                        userRemoteConfigs: [[name: 'origin', url: 'https://lab.ssafy.com/s15-final/S15P31E104.git',
                                             credentialsId: 'gitlab-clone', refspec: '+refs/heads/*:refs/remotes/origin/*']]])
                    env.GIT_COMMIT = scmVars.GIT_COMMIT
                    // 이전 빌드의 Gradle 출력이 실패 댓글에 섞이지 않게 지운다.
                    sh 'rm -f build-android.log build-server.log build-web.log'
                }
            }
        }

        stage('변경 모듈') {
            steps {
                script { postStatus('running') }
                script {
                    isDevPush = env.gitlabActionType == 'PUSH' && env.gitlabSourceBranch == 'dev'
                    def files = changedFiles()
                    if (skipBuild) {
                        echo "이미 성공한 조합(${builtValue})이라 빌드를 건너뛴다."
                    } else if (files == null) {
                        echo '비교 기준을 찾지 못해 전체를 빌드한다.'
                        runAndroid = true
                        runServer = true
                        runWeb = true
                    } else {
                        def paths = files ? files.split('\n') as List : []
                        def both = paths.any { it.startsWith('shared/') || it == 'Jenkinsfile' }
                        runAndroid = both || paths.any { it.startsWith('android/') }
                        runServer = both || paths.any { it.startsWith('server/') }
                        // web/은 shared/를 쓰지 않는다. Jenkinsfile이 바뀌면 이 단계도 같이 돌려 본다.
                        runWeb = paths.any { it.startsWith('web/') || it == 'Jenkinsfile' }
                        androidModules = androidScope(paths)
                    }
                    echo "android=${runAndroid}, server=${runServer}, web=${runWeb}, devPush=${isDevPush}, androidModules=${androidModules ?: '전체'}"
                    if (!skipBuild) {
                        notifyMattermost('STARTED')
                    }
                }
            }
        }

        stage('빌드') {
            when { expression { !skipBuild } }
            // Android·Server·Web을 순서대로 돈다. 병렬로 돌리면 Android Gradle(4GB)·Kotlin daemon과 서버 Gradle·테스트 JVM이
            // 겹쳐 EC2 메모리를 넘겼다(2026-10-28 OOM 세 번). 앞 단계가 실패하면 뒤 단계는 건너뛴다.
            stages {
                // 노트북 agent(9~18시 켜 둠)가 있으면 거기서 제한 없이 돈다. 없으면 EC2에서 동시 작업을 2개로 줄이고
                // Kotlin을 Gradle daemon 안에서 컴파일한다. EC2(15GB)에서 Android만으로 Jenkins 9g를 넘겨 OOM이 났다(2026-10-28).
                stage('Android') {
                    when { expression { runAndroid } }
                    steps {
                        script {
                            if (androidAgentReady()) {
                                try {
                                    node('android') {
                                        try {
                                            checkoutForAndroid()
                                            // 노트북(22스레드, 컨테이너 16GB): 테스트 JVM을 모듈마다 4개, 동시에 최대 8개까지 띄운다.
                                            androidBuild('--max-workers=8 -Plearnrun.testForks=4')
                                        } finally {
                                            publishAndroidTests()
                                            stash name: 'android-log', includes: 'build-android.log', allowEmpty: true
                                        }
                                    }
                                } finally {
                                    unstash 'android-log'
                                }
                                if (isDevPush) {
                                    // controller에 남은 예전 EC2 빌드의 apk-out이 섞이지 않게 지우고 받는다.
                                    sh 'rm -rf apk-out'
                                    unstash 'apk'
                                }
                            } else {
                                try {
                                    androidBuild('--max-workers=2 -Pkotlin.compiler.execution.strategy=in-process')
                                } finally {
                                    publishAndroidTests()
                                    // 다음 Server 단계와 메모리가 겹치지 않게 idletimeout(10분)을 기다리지 않고 daemon을 바로 내린다.
                                    dir('android') {
                                        sh './gradlew --stop || true'
                                    }
                                }
                            }
                            if (isDevPush) {
                                // 다운로드 경로에 못 올려도 빌드·배포는 그대로 성공으로 둔다.
                                catchError(buildResult: 'SUCCESS', stageResult: 'UNSTABLE') {
                                    publishApk()
                                }
                            }
                        }
                    }
                    post {
                        failure {
                            script { failedStages << 'Android' }
                        }
                    }
                }

                stage('Server') {
                    when { expression { runServer } }
                    steps {
                        dir('server') {
                            sh '''#!/bin/bash
                                set -eo pipefail
                                ./gradlew spotlessCheck test 2>&1 | tee ../build-server.log
                            '''
                        }
                    }
                    post {
                        failure {
                            script { failedStages << 'Server' }
                        }
                        always {
                            junit allowEmptyResults: true, testResults: 'server/build/test-results/test/TEST-*.xml'
                        }
                    }
                }

                // Node 22·pnpm은 Jenkins 이미지(infra/jenkins/Dockerfile)에 있다. node_modules·.next는 workspace에 남겨 다음 빌드가 다시 쓴다.
                stage('Web') {
                    when { expression { runWeb } }
                    environment {
                        NEXT_TELEMETRY_DISABLED = '1'
                    }
                    steps {
                        dir('web') {
                            sh '''#!/bin/bash
                                set -eo pipefail
                                {
                                    pnpm install --frozen-lockfile
                                    pnpm lint
                                    pnpm typecheck
                                    pnpm format:check
                                    pnpm build
                                } 2>&1 | tee ../build-web.log
                            '''
                        }
                    }
                    post {
                        failure {
                            script { failedStages << 'Web' }
                        }
                    }
                }
            }
        }

        stage('개발 서버 배포') {
            when { expression { !skipBuild && isDevPush && runServer } }
            environment {
                LEARNRUN_ENV_FILE = '/srv/learnrun-env/server.env'
            }
            steps {
                dir('server') {
                    sh './gradlew bootJar'
                    sh 'docker build --build-arg GIT_COMMIT=${GIT_COMMIT} -t learnrun-server:${GIT_COMMIT} .'
                }
                // 동시에 끝난 dev 빌드가 배포를 겹치거나, 늦게 끝난 옛 커밋이 새 커밋을 덮어쓰지 않게 한다.
                sh '''
                    flock /var/jenkins_home/learnrun-deploy.lock bash -c '
                        last=$(cat /var/jenkins_home/learnrun-deployed 2>/dev/null || true)
                        if [ -n "$last" ] && git cat-file -e "$last^{commit}" 2>/dev/null && git merge-base --is-ancestor "$GIT_COMMIT" "$last"; then
                            echo "더 새 커밋($last)이 이미 배포돼 있어 건너뛴다."
                            exit 0
                        fi
                        bash infra/dev-server/deploy.sh "$GIT_COMMIT"
                        echo "$GIT_COMMIT" > /var/jenkins_home/learnrun-deployed
                    '
                '''
            }
        }
    }

    post {
        always {
            script {
                if (!skipBuild) {
                    // Android lint·Kotlin·Java 경고를 하나로 합쳐 모은다. job 화면 차트도 합계 하나만 그린다(도구별은 빌드 화면 Warnings).
                    recordIssues enabledForFailure: true, skipBlames: true, aggregatingResults: true, trendChartType: 'AGGREGATION_ONLY',
                        tools: [androidLintParser(pattern: 'android/**/build/reports/lint-results-*.xml'), kotlin(), java()]
                }
            }
        }
        success {
            script {
                postStatus('success')
                if (skipBuild) {
                    return
                }
                if (builtFile) {
                    sh "mkdir -p /var/jenkins_home/learnrun-built && echo '${builtValue}' > '${builtFile}'"
                }
                notifyMattermost('SUCCESS')
            }
        }
        unsuccessful {
            script {
                postStatus(currentBuild.currentResult == 'ABORTED' ? 'canceled' : 'failed')
                if (currentBuild.currentResult == 'FAILURE') {
                    commentFailure(currentBuild.currentResult)
                }
                notifyMattermost(currentBuild.currentResult)
            }
        }
    }
}
