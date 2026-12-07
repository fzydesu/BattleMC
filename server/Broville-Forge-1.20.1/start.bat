@echo off
setlocal
cd /d "%~dp0"
set "JAVA_EXE=%MCMAP_JAVA%"
if not defined JAVA_EXE if exist "%APPDATA%\.minecraft\runtime\java-runtime-beta\bin\java.exe" set "JAVA_EXE=%APPDATA%\.minecraft\runtime\java-runtime-beta\bin\java.exe"
if not defined JAVA_EXE if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
if not defined JAVA_EXE set "JAVA_EXE=java"
"%JAVA_EXE%" @user_jvm_args.txt @libraries/net/minecraftforge/forge/1.20.1-47.4.28/win_args.txt nogui %*
set "RESULT=%errorlevel%"
if not "%RESULT%"=="0" pause
exit /b %RESULT%
