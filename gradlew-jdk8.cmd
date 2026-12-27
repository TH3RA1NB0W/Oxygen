@echo off
@rem ===========================================================================
@rem  gradlew-jdk8.cmd - run Gradle 8.14.9 on JDK 17 with the Java 8 toolchain
@rem
@rem  Why: this project uses Architectury Loom 0.10.0.5 + Gradle 8.14.9 and
@rem  Kotlin 2.0.21. The Gradle daemon needs JDK 17, while compilation and
@rem  the Minecraft runtime target Java 8 (Gradle Java toolchain).
@rem
@rem  This wrapper sets JAVA_HOME for this one build only and passes the JDK 8
@rem  toolchain path to Gradle; it does not modify any system environment
@rem  variable.
@rem
@rem  Usage: replace "gradlew" with "gradlew-jdk8", e.g.
@rem      gradlew-jdk8.cmd build
@rem      gradlew-jdk8.cmd compileKotlin compileJava
@rem      gradlew-jdk8.cmd runClient          (mapped to runDevClient, see below)
@rem
@rem  JDK 8 lookup order (toolchain):
@rem    1) JAVA8_HOME environment variable (set this to point at your own JDK 8)
@rem    2) %USERPROFILE%\.jdks\azul-1.8.0_514  (where IntelliJ puts downloaded JDKs)
@rem    3) %USERPROFILE%\.jdks\*1.8*
@rem    4) %ProgramFiles%\Java\jdk1.8*
@rem
@rem  JDK 17 lookup order (runs Gradle):
@rem    1) JAVA17_HOME environment variable
@rem    2) %USERPROFILE%\.jdks\*17*
@rem    3) %ProgramFiles%\Java\jdk-17*
@rem    4) current JAVA_HOME
@rem ===========================================================================

if "%OS%"=="Windows_NT" setlocal
set "JDK8="

if defined JAVA8_HOME if exist "%JAVA8_HOME%\bin\java.exe" set "JDK8=%JAVA8_HOME%"

if not defined JDK8 if exist "%USERPROFILE%\.jdks\azul-1.8.0_514\bin\java.exe" set "JDK8=%USERPROFILE%\.jdks\azul-1.8.0_514"

if not defined JDK8 for /d %%D in ("%USERPROFILE%\.jdks\*1.8*") do if exist "%%D\bin\java.exe" if not defined JDK8 set "JDK8=%%D"

if not defined JDK8 for /d %%D in ("%ProgramFiles%\Java\jdk1.8*") do if exist "%%D\bin\java.exe" if not defined JDK8 set "JDK8=%%D"

if not defined JDK8 goto noJdk8

set "JDK17="

if defined JAVA17_HOME if exist "%JAVA17_HOME%\bin\java.exe" set "JDK17=%JAVA17_HOME%"

if not defined JDK17 for /d %%D in ("%USERPROFILE%\.jdks\*17*") do if exist "%%D\bin\java.exe" if not defined JDK17 set "JDK17=%%D"

if not defined JDK17 for /d %%D in ("%ProgramFiles%\Java\jdk-17*") do if exist "%%D\bin\java.exe" if not defined JDK17 set "JDK17=%%D"

if not defined JDK17 if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JDK17=%JAVA_HOME%"

if not defined JDK17 goto noJdk17

echo [gradlew-jdk8] GRADLE_JVM=%JDK17%
echo [gradlew-jdk8] JAVA8_TOOLCHAIN=%JDK8%
set "JAVA_HOME=%JDK17%"

rem Loom 0.10.0.5's RunGameTask is rejected by Gradle 8.x task validation, so the
rem build registers an equivalent JavaExec task named runDevClient; map runClient to it.
set "GRADLE_ARGS="
:argloop
if "%~1"=="" goto argdone
if /i "%~1"=="runClient" (
    set "GRADLE_ARGS=%GRADLE_ARGS% runDevClient"
) else (
    set "GRADLE_ARGS=%GRADLE_ARGS% %1"
)
shift
goto argloop
:argdone

call "%~dp0gradlew.bat" "-Dorg.gradle.java.installations.paths=%JDK8%" %GRADLE_ARGS%
exit /b %ERRORLEVEL%

:noJdk8
echo.
echo [ERROR] No JDK 8 found. Compilation and the Minecraft runtime need the Java 8 toolchain.
echo.
echo Fix this in either way:
echo   1. In IntelliJ IDEA use "Download JDK" and pick 1.8 (Azul Zulu / Temurin);
echo      it is installed under %USERPROFILE%\.jdks\ and this script will find it.
echo   2. Point JAVA8_HOME at an existing JDK 8 folder, for example:
echo        set JAVA8_HOME=C:\path\to\jdk1.8
echo      then run this script again.
echo.
exit /b 1

:noJdk17
echo.
echo [ERROR] No JDK 17 found. Gradle 8.14.9 must run on JDK 17.
echo.
echo Fix this in either way:
echo   1. Install JDK 17 (Temurin / Azul) under %USERPROFILE%\.jdks\ so this script finds it.
echo   2. Point JAVA17_HOME at an existing JDK 17 folder, for example:
echo        set JAVA17_HOME=C:\path\to\jdk-17
echo      then run this script again.
echo.
exit /b 1
