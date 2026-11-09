"""004 Java 계산으로 공용 RECORD 경계 표본을 확인한다. 저장소 루트에서 python으로 실행한다.

표준 거리 6개는 WorldRecordLimit.RECORDS를 직접 읽고, 보간·외삽 거리 3개만 더한다.
JSON과 Kotlin 표본의 일치는 GoalInputCasesParityTest가 별도로 확인한다.
필요 도구: JDK 21 이상(java, javac). 세계 기록 수치·VDOT 식을 복제하지 않는다.
"""

import json
import math
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
HELPER = """
import com.learnrun.stage.rule.WorldRecordLimit;
import java.util.ArrayList;
public class Boundaries {
  public static void main(String[] args) {
    var distances = new ArrayList<Double>();
    WorldRecordLimit.RECORDS.forEach(r -> distances.add(r.distanceMeters()));
    distances.addAll(java.util.List.of(1000.0, 7500.0, 15000.0));
    for (double d : distances) System.out.println(d + "," + WorldRecordLimit.minRecordMs(d));
  }
}
"""


def main():
    with tempfile.TemporaryDirectory(prefix="learnrun-goal-boundaries-") as folder:
        temporary = Path(folder)
        helper = temporary / "Boundaries.java"
        helper.write_text(HELPER, encoding="utf-8")
        sources = ROOT / "server/src/main/java/com/learnrun/stage/rule"
        subprocess.run(
            ["javac", "-d", folder, str(sources / "Vdot.java"),
             str(sources / "WorldRecordLimit.java"), str(helper)], check=True,
        )
        values = subprocess.check_output(["java", "-cp", folder, "Boundaries"], text=True)
    cases = json.loads((ROOT / "shared/onboarding/goal-input-cases.json").read_text(encoding="utf-8"))["cases"]
    checked = 0
    for line in values.splitlines():
        distance, limit = map(float, line.split(","))
        for time in (math.floor(limit) - 1, math.floor(limit), math.floor(limit) + 1):
            matches = [case for case in cases if case["axis"] == "RECORD"
                       and case["input"] == {"distanceMeters": distance, "targetTimeMs": time}]
            expected = ([{"code": "TARGET_TIME_OUT_OF_RANGE", "field": "goal.targetTimeMs"}]
                        if time <= limit else [])
            if len(matches) != 1 or matches[0]["expected"] != expected:
                raise AssertionError(f"경계 표본 불일치: {distance}m, {time}ms, 한계 {limit}")
            checked += 1
    print(f"004 세계 기록 경계 {checked}개 확인 완료")


if __name__ == "__main__":
    main()
