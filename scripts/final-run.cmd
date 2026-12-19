@echo off
title NUCLEOSOME final verification
cd /d "%~dp0.."
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0final-run.ps1"
