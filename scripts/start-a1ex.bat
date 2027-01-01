@echo off
setlocal
chcp 65001 >nul
title A1ex — Local Personal AI Agent Harness

set "SCRIPT_DIR=%~dp0"
set "JAR_PATH=%SCRIPT_DIR%..\a1ex-server\target\a1ex-server-1.0.0.jar"
if not exist "%JAR_PATH%" (
    set "JAR_PATH=%SCRIPT_DIR%a1ex-server-1.0.0.jar"
)

if not exist "%JAR_PATH%" (
    echo [A1ex] 未找到可执行 JAR，请先运行 mvnw.cmd clean verify 进行构建。
    pause
    exit /b 1
)

echo [A1ex] 正在启动本地个人智能体引擎 (http://127.0.0.1:18789) ...
start "" cmd /c "timeout /t 3 /nobreak >nul && start http://127.0.0.1:18789"
java -jar "%JAR_PATH%"
endlocal
