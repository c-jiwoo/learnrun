// Jenkinsfile의 실제 함수를 읽어 부분·전체 빌드의 작업 목록과 JUnit 수집 범위를 검증한다.
// 실행: groovy scripts/tests/test_jenkins_test_results.groovy (Ant가 classpath에 있어야 한다.)
import org.apache.tools.ant.DirectoryScanner
import java.nio.file.Files

def root = new File('.').canonicalFile
def source = new File(root, 'Jenkinsfile').getText('UTF-8')
def pipelineStart = source.indexOf('\npipeline {')
assert pipelineStart > 0
def published = []
def binding = new Binding([
    readFile: { String path -> new File(root, path).getText('UTF-8') },
    junit: { Map options -> published << options },
    error: { String message -> throw new IllegalStateException(message) },
])
// 전체 Jenkinsfile도 컴파일하고, 테스트에서는 실제 파이프라인을 실행하지 않는다.
new GroovyShell().parse(source)
def script = new GroovyShell(binding).parse(source.substring(0, pipelineStart))
int checks = 0
def check = { boolean condition, String scenario ->
    assert condition: scenario
    checks++
}
def selected = [':feature:engagement', ':app']
def tasks = script.androidTestTasks(selected)
check(tasks == [':feature:engagement:testDebugUnitTest', ':app:testFakeDebugUnitTest'], '부분 빌드 작업')
check(script.androidPhases(selected).find { it[0] == '단위 테스트' }[1] == tasks.join(' '), '실행 목록 일치')
check(script.androidPhases(null).find { it[0] == '단위 테스트' }[1] == script.androidTestTasks(null).join(' '), '전체 실행 목록 일치')
check(script.androidTestTasks([':core:domain', ':core:fixtures']) == [':core:domain:test', ':core:fixtures:test'], 'JVM 테스트 경로')
check(script.androidTestTasks([':core:simulator', ':benchmark']).isEmpty(), '실행하지 않는 모듈 제외')
check(script.androidTestTasks([':app', ':app']).size() == 1, '중복 제거')

def workspace = Files.createTempDirectory('jenkins-test-results-').toFile()
try {
    def files = [
        'android/feature/engagement/build/test-results/testDebugUnitTest/TEST-current.xml',
        'android/app/build/test-results/testFakeDebugUnitTest/TEST-current.xml',
        'android/app/build/test-results/testServerDebugUnitTest/TEST-old.xml',
        'android/app/build/test-results/testFakeReleaseUnitTest/TEST-old.xml',
        'android/core/data/build/test-results/testFakeDebugUnitTest/TEST-old.xml',
        'android/feature/friends/build/test-results/testDebugUnitTest/TEST-removed.xml',
        'android/core/fixtures/build/test-results/test/TEST-current.xml',
    ]
    files.each { path ->
        def file = new File(workspace, path)
        file.parentFile.mkdirs()
        file.text = '<testsuite tests="1" failures="1"><testcase name="failure"><failure/></testcase></testsuite>'
    }
    def collect = { modules ->
        def scanner = new DirectoryScanner()
        scanner.setBasedir(workspace)
        scanner.setIncludes(script.androidTestResults(modules).split(',') as String[])
        scanner.scan()
        scanner.includedFiles.collect { it.replace(File.separatorChar, '/' as char) }.toSet()
    }
    check(collect(selected) == files.take(2).toSet(), '부분 빌드는 다른 모듈·변형의 과거 실패를 제외')
    check(collect(null) == [files[0], files[1], files[4], files[6]].toSet(), '전체 빌드는 현재 모듈의 실행 변형과 JVM만 수집')
    script.setProperty('androidModules', selected)
    script.publishAndroidTests()
    check(published == [[allowEmptyResults: true, testResults: script.androidTestResults(selected)]], '실패 무시 옵션 없이 JUnit에 전달')
    check(new File(workspace, files[0]).text.contains('failures="1"'), '선택된 실패 결과는 보존')
    script.setProperty('androidModules', [':core:simulator'])
    script.publishAndroidTests()
    check(published.size() == 1, '테스트가 없는 범위는 빈 패턴으로 전체 수집하지 않음')
} finally {
    assert workspace.canonicalFile.parentFile == new File(System.getProperty('java.io.tmpdir')).canonicalFile
    assert workspace.name.startsWith('jenkins-test-results-')
    assert workspace.deleteDir()
}
println "Jenkins 테스트 결과 수집 검증 ${checks}건 통과"
