@echo off
setlocal
cd /d %~dp0..
set "RFL=%RUNNER_TEMP%\rfl"
set "CORE=platforms\linux\app\src\core_module"
set "OUT=%RUNNER_TEMP%\OrionCodeGen.exe"
echo Compiling OrionCodeGen with MSVC...
cl /nologo /std:c++20 /EHsc /permissive- /Zc:__cplusplus /bigobj /I"%RFL%\include" /I"%RFL%\include\rfl\thirdparty" /I"%CORE%" /I"%CORE%\core" /I"%CORE%\common" /I"%CORE%\common\include" /IOrionBackend OrionCodeGen\gen_native_types.cpp /Fo"%RUNNER_TEMP%\gen.obj" /Fe:"%OUT%"
if errorlevel 1 ( echo OrionCodeGen compile failed & exit /b 1 )
if not exist "%OUT%" ( echo OrionCodeGen.exe was not produced & exit /b 1 )
mkdir OrionBackend\generated 2>nul
mkdir Orion\Interop\Generated 2>nul
"%OUT%" "%CD%\"
if errorlevel 1 ( echo OrionCodeGen run failed & exit /b 1 )
if not exist Orion\Interop\Generated\NativeTypes.cs ( echo NativeTypes.cs missing & exit /b 1 )
dir Orion\Interop\Generated
exit /b 0
