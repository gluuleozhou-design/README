@echo off
rem Trains Nova on this PC. Double-click to start; close the window to stop; run again to continue.
rem Everything is installed inside this folder. Delete the folder to remove it all.
title Nova training
cd /d "%~dp0"
if not exist training\start.py goto :zipped
set "UV_PYTHON_INSTALL_DIR=%~dp0tools\python"
set "UV_CACHE_DIR=%~dp0tools\cache"
set "UV_PYTHON_PREFERENCE=only-managed"
if exist .venv\ready goto :run
echo First-time setup: downloading Python and PyTorch, about 3 GB. This happens only once.
if exist tools\uv.exe goto :packages
if not exist tools mkdir tools
curl -fL --retry 3 -o tools\uv.zip https://github.com/astral-sh/uv/releases/download/0.14.0/uv-x86_64-pc-windows-msvc.zip
if errorlevel 1 goto :fail
tar -xf tools\uv.zip -C tools
if errorlevel 1 goto :fail
del tools\uv.zip
:packages
tools\uv.exe venv --allow-existing --python 3.12 .venv
if errorlevel 1 goto :fail
tools\uv.exe pip install --python .venv\Scripts\python.exe torch==2.14.1 --index-url https://download.pytorch.org/whl/cu130
if errorlevel 1 goto :fail
tools\uv.exe pip install --python .venv\Scripts\python.exe -r training\requirements.txt
if errorlevel 1 goto :fail
rem PyTorch needs the Microsoft C++ runtime; put our copy beside this folder's own Python.
for /d %%D in (tools\python\cpython-3.12*) do copy /y engine\build\*140*.dll %%D\ >nul
.venv\Scripts\python.exe -c "import torch, onnxruntime"
if errorlevel 1 goto :fail
echo ready> .venv\ready
:run
.venv\Scripts\python.exe -W ignore training\start.py %*
if errorlevel 1 goto :fail
pause
exit /b 0
:zipped
echo Please extract the whole zip file first (right-click it, Extract All), then run this from the extracted folder.
pause
exit /b 1
:fail
echo.
echo Training stopped. If there is an error above, fix it and run this again; finished work is kept.
pause
exit /b 1
