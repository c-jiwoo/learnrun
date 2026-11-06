// 실행: java -cp '<Gradle 배포판>/lib/*' groovy.ui.GroovyMain scripts/tests/jenkins_pipeline_test.groovy
// Jenkins 서버 없이 실제 Jenkinsfile의 분기와 변경 감지 함수를 실행한다.
def loadPipeline(Map environment, Map files = [:]) {
    def commands = []
    def artifacts = []
    def binding = new Binding([
        env: environment,
        pipeline: { Closure ignored -> },
        sh: { arg ->
            def command = arg instanceof Map ? arg.script : arg
            commands << command
            if (!(arg instanceof Map)) return null
            if (command.startsWith('cat ')) {
                return files[command.split("'")[1]] ?: ''
            }
            if (arg.returnStatus) return 0
            if (command.startsWith('git rev-parse')) return 'target-sha\n'
            if (command.startsWith('git diff')) return 'server/src/main/java/Changed.java\n'
            return ''
        },
        dir: { String path, Closure body -> body() },
        archiveArtifacts: { Map args -> artifacts << args },
        withCredentials: { List credentials, Closure body -> body() },
        string: { Map args -> args },
    ])
    def script = new GroovyShell(binding).parse(new File('Jenkinsfile'))
    script.run()
    return [script: script, commands: commands, artifacts: artifacts]
}

// dev 검사 성공은 main의 최초 배포·재시도를 생략하게 해서는 안 된다.
for (branch in ['dev', 'main']) {
    def fixture = loadPipeline(
        [gitlabActionType: 'PUSH', gitlabSourceBranch: branch, GIT_COMMIT: 'new-sha'],
        [('/var/jenkins_home/learnrun-built/' + branch): 'previous-sha'],
    )
    assert fixture.script.changedFiles().startsWith('server/')
    assert fixture.script.builtFile == '/var/jenkins_home/learnrun-built/' + branch
    assert !fixture.script.skipBuild
    assert fixture.commands.any { it == 'git diff --name-only previous-sha HEAD' }
}

def firstRelease = loadPipeline(
    [gitlabActionType: 'PUSH', gitlabSourceBranch: 'main', GIT_COMMIT: 'new-sha'],
    ['/var/jenkins_home/learnrun-built/dev': 'new-sha'],
)
assert firstRelease.script.changedFiles() == null
assert !firstRelease.script.skipBuild

def repeatedRelease = loadPipeline(
    [gitlabActionType: 'PUSH', gitlabSourceBranch: 'main', GIT_COMMIT: 'same-sha'],
    ['/var/jenkins_home/learnrun-built/main': 'same-sha'],
)
assert repeatedRelease.script.changedFiles() == ''
assert repeatedRelease.script.skipBuild

// 릴리스 MR은 main과 합쳐 검사하지만 배포 이벤트가 아니다.
def releaseMr = loadPipeline([
    gitlabActionType: 'MERGE', gitlabSourceBranch: 'dev', gitlabTargetBranch: 'main',
    gitlabMergeRequestIid: '123', GIT_COMMIT: 'source-sha',
])
releaseMr.script.changedFiles()
assert releaseMr.script.builtFile.endsWith('/mr-123')
assert releaseMr.script.builtValue == 'source-sha target-sha'
assert releaseMr.commands.any { it.endsWith('merge --no-edit --no-ff origin/main') }

// main push만 배포·서버 연결 APK를 만들고, MR·dev push·수동 실행은 배포하지 않는다.
for (event in [
    [action: 'PUSH', branch: 'main', release: true],
    [action: 'PUSH', branch: 'dev', release: false],
    [action: 'MERGE', branch: 'main', release: false],
    [action: 'NOTE', branch: 'main', release: false],
    [action: null, branch: null, release: false],
]) {
    def fixture = loadPipeline([
        gitlabActionType: event.action, gitlabSourceBranch: event.branch, GIT_COMMIT: 'sha',
    ])
    assert fixture.script.isReleasePushEvent() == event.release
    fixture.script.isReleasePush = fixture.script.isReleasePushEvent()
    fixture.script.runServer = true
    assert fixture.script.shouldDeployRelease() == event.release
    fixture.script.androidBuild('--max-workers=2')
    assert fixture.commands.any { it.contains(':app:assembleServerDebug') } == event.release
    assert !fixture.artifacts.empty == event.release
    fixture.script.skipBuild = true
    assert !fixture.script.shouldDeployRelease()
    fixture.script.skipBuild = false
    fixture.script.runServer = false
    assert !fixture.script.shouldDeployRelease()
}
println 'PASS: 브랜치별 변경 감지·중복 생략·릴리스 MR·배포·APK 분기'
