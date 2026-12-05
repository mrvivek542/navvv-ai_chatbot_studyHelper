@echo off
setlocal EnableDelayedExpansion
echo ========================================================
echo         StudyMind AI - Starting Application
echo ========================================================

REM Load environment variables from .env if present
if exist ".env" (
    echo [INFO] Loading environment variables from .env...
    for /f "usebackq eol=# tokens=1,* delims==" %%A in (".env") do (
        if not "%%A"=="" (
            set "%%A=%%B"
        )
    )
) else (
    echo [WARN] No .env file found. Copy .env.example to .env and configure DB/API settings.
)

REM Auto-detect JDK 21 if JAVA_HOME is not already set
if "%JAVA_HOME%"=="" (
    for /d %%D in ("%USERPROFILE%\.jdks\jdk-21*" "C:\Program Files\Eclipse Adoptium\jdk-21*") do (
        if exist "%%D\bin\java.exe" set "JAVA_HOME=%%D"
    )
)
if not "%JAVA_HOME%"=="" (
    set "PATH=%JAVA_HOME%\bin;%PATH%"
    echo [INFO] Using JAVA_HOME=%JAVA_HOME%
)

echo [INFO] Ensure PostgreSQL is running (e.g. docker compose up -d postgres or local PostgreSQL 16).
echo.

REM Check if mvn is available in system PATH
where mvn >nul 2>nul
if %errorlevel% equ 0 (
    echo [INFO] System Maven detected. Starting Spring Boot...
    mvn spring-boot:run
    goto end
)

REM Check if portable maven exists in parent directory
if exist "..\maven\apache-maven-3.9.9\bin\mvn.cmd" (
    echo [INFO] Portable Maven detected in parent directory. Starting Spring Boot...
    "..\maven\apache-maven-3.9.9\bin\mvn.cmd" spring-boot:run
    goto end
)

echo [ERROR] Apache Maven was not found on your system PATH or in ..\maven\.
echo Please ensure Java 21+ and Maven 3.9+ are installed.
echo Visit https://maven.apache.org/download.cgi to download Maven.
pause

:end
endlocal
