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
$components = ($refs | ForEach-Object { "<ComponentRef Id='$_'/>" }) -join [Environment]::NewLine
$xml = @"
<Wix xmlns="http://wixtoolset.org/schemas/v4/wxs">
  <Package Name="OrionX" Manufacturer="OrionX community" Version="$major.$minor.$build" UpgradeCode="B7B0A6E4-47F1-4E09-9B3C-74E8A6ECA9DF" Scope="perMachine">
    <MajorUpgrade DowngradeErrorMessage="A newer OrionX version is installed."/>
    <MediaTemplate EmbedCab="yes"/>
    <Property Id="ARPURLINFOABOUT" Value="https://github.com/2E0LXY/orion-windows"/>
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
          <RegistryValue Root="HKLM" Key="Software\Classes\OrionXHTML" Name="URL Protocol" Value="" Type="string"/>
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
    <Feature Id="Main" Title="OrionX" Level="1">
      $components
      <ComponentRef Id="BrowserRegistration"/>
      <ComponentRef Id="StartMenuLink"/>
    </Feature>
  </Package>
</Wix>
"@
$wxs = Join-Path $env:RUNNER_TEMP 'OrionX.wxs'
Set-Content -LiteralPath $wxs -Value $xml -Encoding utf8
& wix build -arch x64 -o $Output $wxs
if ($LASTEXITCODE -ne 0 -or -not (Test-Path $Output)) { throw 'WiX build failed' }
