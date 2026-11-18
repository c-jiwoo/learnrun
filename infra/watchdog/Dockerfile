# Jenkins 감시 스크립트. 표준 라이브러리만 쓴다.
FROM python:3.12-slim
WORKDIR /app
COPY jenkins_watchdog.py .
CMD ["python3", "-u", "jenkins_watchdog.py"]
