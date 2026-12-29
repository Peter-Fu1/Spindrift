@echo off
chcp 65001 >nul
cd /d "%~dp0"
node find-ui-text.cjs
if errorlevel 1 pause
