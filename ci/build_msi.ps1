param([Parameter(Mandatory)][string]$PublishDir,[Parameter(Mandatory)][string]$Output)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path $PublishDir).Path
$version = (Get-Content VERSION -Raw).Trim()
if ($version -notmatch '^(\d+)\.(\d+)') { throw "Invalid VERSION: $version" }
$major = [int]$Matches[1]; $minor = [int]$Matches[2]; $build = [int]$env:GITHUB_RUN_NUMBER
if ($major -gt 255 -or $minor -gt 255 -or $build -gt 65535) { throw 'MSI version exceeds limits' }
function Esc($s) { [System.Security.SecurityElement]::Escape($s) }
function Id($s) { 'I' + [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($s.ToLowerInvariant()))).Substring(0,32) }
$refs = [Collections.Generic.List[string]]::new()
function EmitTree($dir) {
  foreach ($file in Get-ChildItem -LiteralPath $dir -File | Sort-Object Name) {
    $rel = [IO.Path]::GetRelativePath($root,$file.FullName)
    $id = Id $rel
    $refs.Add($id)
    $fid = if ($rel -eq 'Orion.exe') { 'OrionExe' } else { "F$id" }
    "<Component Id='$id' Guid='*'><File Id='$fid' Source='$(Esc $file.FullName)' KeyPath='yes'/></Component>"
  }
  foreach ($sub in Get-ChildItem -LiteralPath $dir -Directory | Sort-Object Name) {
    $id = Id ([IO.Path]::GetRelativePath($root,$sub.FullName))
    "<Directory Id='D$id' Name='$(Esc $sub.Name)'>"
    EmitTree $sub.FullName
    '</Directory>'
  }
}
$tree = (EmitTree $root) -join [Environment]::NewLine
# Branded UI (Claude, claude/windows-polish): WixUI_InstallDir with OrionX artwork, licence page and "Launch OrionX".
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$dialogBmp = Join-Path $repo 'icons\installer\dialog.bmp'
$bannerBmp = Join-Path $repo 'icons\installer\banner.bmp'
$appIcon = Join-Path $repo 'Orion\Assets\orion.ico'
foreach ($f in @($dialogBmp, $bannerBmp, $appIcon)) { if (-not (Test-Path $f)) { throw "Missing installer asset $f" } }
$licenceRtf = Join-Path $env:RUNNER_TEMP 'OrionX-Licence.rtf'
$lic = (Get-Content (Join-Path $repo 'LICENSE') -Raw) -replace '\\','\\' -replace '\{','\{' -replace '\}','\}'
$lic = ($lic -replace "`r`n","`n" -split "`n") -join "\par`n"
Set-Content -LiteralPath $licenceRtf -Encoding ascii -Value ("{\rtf1\ansi\deff0{\fonttbl{\f0 Segoe UI;}}\fs18 OrionX is free software. Bundled components keep their own licences (CEF/Chromium, .NET, Windows App SDK, Microsoft C++ runtime).\par\par`n" + $lic + "}")
foreach ($ext in @('WixToolset.UI.wixext/4.0.6', 'WixToolset.Util.wixext/4.0.6')) {
  & wix extension add -g $ext
  if ($LASTEXITCODE -ne 0) { throw "wix extension add $ext failed" }
}
$components = ($refs | ForEach-Object { "<ComponentRef Id='$_'/>" }) -join [Environment]::NewLine
$xml = @"
<Wix xmlns="http://wixtoolset.org/schemas/v4/wxs" xmlns:ui="http://wixtoolset.org/schemas/v4/wxs/ui">
  <Package Name="OrionX" Manufacturer="OrionX community" Version="$major.$minor.$build" UpgradeCode="B7B0A6E4-47F1-4E09-9B3C-74E8A6ECA9DF" Scope="perMachine">
    <MajorUpgrade DowngradeErrorMessage="A newer OrionX version is installed."/>
    <MediaTemplate EmbedCab="yes"/>
    <Property Id="ARPURLINFOABOUT" Value="https://github.com/2E0LXY/orion-windows"/>
    <Icon Id="OrionXIcon" SourceFile="$(Esc $appIcon)"/>
    <Property Id="ARPPRODUCTICON" Value="OrionXIcon"/>
    <WixVariable Id="WixUIDialogBmp" Value="$(Esc $dialogBmp)"/>
    <WixVariable Id="WixUIBannerBmp" Value="$(Esc $bannerBmp)"/>
    <WixVariable Id="WixUILicenseRtf" Value="$(Esc $licenceRtf)"/>
    <Property Id="WIXUI_EXITDIALOGOPTIONALCHECKBOXTEXT" Value="Launch OrionX"/>
    <Property Id="WIXUI_EXITDIALOGOPTIONALCHECKBOX" Value="1"/>
    <Property Id="WixShellExecTarget" Value="[#OrionExe]"/>
    <CustomAction Id="LaunchOrionX" BinaryRef="Wix4UtilCA_X64" DllEntry="WixShellExec" Impersonate="yes" Return="ignore"/>
    <UI>
      <ui:WixUI Id="WixUI_InstallDir" InstallDirectory="INSTALLFOLDER"/>
      <Publish Dialog="ExitDialog" Control="Finish" Event="DoAction" Value="LaunchOrionX" Condition="WIXUI_EXITDIALOGOPTIONALCHECKBOX = 1 AND NOT Installed"/>
    </UI>
    <StandardDirectory Id="ProgramFiles64Folder">
      <Directory Id="INSTALLFOLDER" Name="OrionX">
        $tree
        <Component Id="BrowserRegistration" Guid="*">
          <RegistryValue Root="HKLM" Key="Software\RegisteredApplications" Name="OrionX" Value="Software\Clients\StartMenuInternet\OrionX\Capabilities" Type="string" KeyPath="yes"/>
          <RegistryValue Root="HKLM" Key="Software\Clients\StartMenuInternet\OrionX" Value="OrionX" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Clients\StartMenuInternet\OrionX\Capabilities" Name="ApplicationName" Value="OrionX" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Clients\StartMenuInternet\OrionX\Capabilities" Name="ApplicationDescription" Value="OrionX community browser" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Clients\StartMenuInternet\OrionX\Capabilities\URLAssociations" Name="http" Value="OrionXHTML" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Clients\StartMenuInternet\OrionX\Capabilities\URLAssociations" Name="https" Value="OrionXHTML" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Clients\StartMenuInternet\OrionX\Capabilities\FileAssociations" Name=".html" Value="OrionXHTML" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Clients\StartMenuInternet\OrionX\Capabilities\FileAssociations" Name=".htm" Value="OrionXHTML" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Clients\StartMenuInternet\OrionX\shell\open\command" Value="&quot;[INSTALLFOLDER]Orion.exe&quot;" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Clients\StartMenuInternet\OrionX\Capabilities" Name="ApplicationIcon" Value="[INSTALLFOLDER]Orion.exe,0" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Clients\StartMenuInternet\OrionX\DefaultIcon" Value="[INSTALLFOLDER]Orion.exe,0" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Classes\OrionXHTML" Value="OrionX HTML Document" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Classes\OrionXHTML\DefaultIcon" Value="[INSTALLFOLDER]Orion.exe,0" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Classes\OrionXHTML\Application" Name="ApplicationName" Value="OrionX" Type="string"/>
          <RegistryValue Root="HKLM" Key="Software\Classes\OrionXHTML\shell\open\command" Value="&quot;[INSTALLFOLDER]Orion.exe&quot; &quot;%1&quot;" Type="string"/>
        </Component>
      </Directory>
    </StandardDirectory>
    <StandardDirectory Id="ProgramMenuFolder">
      <Component Id="StartMenuLink" Guid="*">
        <Shortcut Id="OrionShortcut" Name="OrionX" Target="[#OrionExe]" WorkingDirectory="INSTALLFOLDER"/>
        <RegistryValue Root="HKLM" Key="Software\OrionX\Installer" Name="StartMenu" Value="1" Type="integer" KeyPath="yes"/>
      </Component>
    </StandardDirectory>
    <StandardDirectory Id="DesktopFolder">
      <Component Id="DesktopLink" Guid="*">
        <Shortcut Id="OrionDesktopShortcut" Name="OrionX" Description="OrionX Browser" Target="[#OrionExe]" WorkingDirectory="INSTALLFOLDER"/>
        <RegistryValue Root="HKLM" Key="Software\OrionX\Installer" Name="DesktopShortcut" Value="1" Type="integer" KeyPath="yes"/>
      </Component>
    </StandardDirectory>
    <Feature Id="Main" Title="OrionX" Level="1">
      $components
      <ComponentRef Id="BrowserRegistration"/>
      <ComponentRef Id="StartMenuLink"/>
      <ComponentRef Id="DesktopLink"/>
    </Feature>
  </Package>
</Wix>
"@
$wxs = Join-Path $env:RUNNER_TEMP 'OrionX.wxs'
Set-Content -LiteralPath $wxs -Value $xml -Encoding utf8
& wix build -arch x64 -ext WixToolset.UI.wixext -ext WixToolset.Util.wixext -o $Output $wxs
if ($LASTEXITCODE -ne 0 -or -not (Test-Path $Output)) { throw 'WiX build failed' }
