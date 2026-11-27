@echo off
setlocal
set VERSION=8.12
if "%GRADLE_USER_HOME%"=="" set GRADLE_USER_HOME=%USERPROFILE%\.gradle
set BASE=%GRADLE_USER_HOME%\bootstrap\gradle-%VERSION%
set GRADLE=%BASE%\bin\gradle.bat
if not exist "%GRADLE%" (
  if not exist "%GRADLE_USER_HOME%\bootstrap" mkdir "%GRADLE_USER_HOME%\bootstrap"
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$u='https://services.gradle.org/distributions/gradle-%VERSION%-bin.zip'; $z='%GRADLE_USER_HOME%\bootstrap\gradle-%VERSION%-bin.zip'; Invoke-WebRequest -Uri $u -OutFile $z; Expand-Archive -Path $z -DestinationPath '%GRADLE_USER_HOME%\bootstrap' -Force"
  if errorlevel 1 exit /b 1
)
call "%GRADLE%" %*
exit /b %ERRORLEVEL%
