# Windows 本机快速启动前后端（开发联调，不写入任何密钥）
# 用法：
#   powershell -ExecutionPolicy Bypass -File scripts/deploy-local.ps1
#   powershell -ExecutionPolicy Bypass -File scripts/deploy-local.ps1 -WithAgent -AgentApiKey 'sk-...' -AgentBaseUrl 'https://api.deepseek.com' -AgentModel 'deepseek-chat'
param(
  [int]$BackendPort = 8080,
  [int]$FrontendPort = 19399,
  [string]$DbName = 'course_scheduling',
  [string]$DbUser = 'root',
  [string]$DbPassword = '123456',
  [string]$JwtSecret = '',
  [switch]$WithAgent,
  [string]$AgentApiKey = '',
  [string]$AgentBaseUrl = 'https://api.deepseek.com',
  [string]$AgentModel = 'deepseek-chat'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$serverDir = Join-Path $root 'course-scheduling-server'
$webDir = Join-Path $root 'course-scheduling-web'

if (-not $JwtSecret) {
  $bytes = New-Object byte[] 32
  [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
  $JwtSecret = -join ($bytes | ForEach-Object { $_.ToString('x2') })
}

Write-Host '[deploy-local] 构建后端 jar'
Push-Location $serverDir
try { mvn -q -DskipTests package } finally { Pop-Location }
$jar = Join-Path $serverDir 'target/course-scheduling-server-1.0.0.jar'
if (-not (Test-Path $jar)) { throw "未找到后端制品: $jar" }

$env:SPRING_PROFILES_ACTIVE = 'dev'
$env:SERVER_PORT = "$BackendPort"
$env:SPRING_DATASOURCE_URL = "jdbc:mysql://127.0.0.1:3306/$DbName?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true"
$env:SPRING_DATASOURCE_USERNAME = $DbUser
$env:SPRING_DATASOURCE_PASSWORD = $DbPassword
$env:APP_JWT_SECRET = $JwtSecret
$env:APP_UPLOAD_DIR = Join-Path $serverDir 'data/uploads'
$env:APP_AGENT_ENABLED = if ($WithAgent) { 'true' } else { 'false' }
if ($WithAgent) {
  if (-not $AgentApiKey) { throw '启用教师助手时需传 -AgentApiKey' }
  $env:APP_AGENT_BASE_URL = $AgentBaseUrl
  $env:APP_AGENT_API_KEY = $AgentApiKey
  $env:APP_AGENT_MODEL = $AgentModel
  $env:APP_AGENT_ALLOWED_BASE_URLS = $AgentBaseUrl
}

Write-Host '[deploy-local] 启动后端'
$backend = Start-Process -FilePath 'java' -ArgumentList @('-jar', "`"$jar`"") -WorkingDirectory $serverDir -PassThru
Write-Host "[deploy-local] 后端 PID=$($backend.Id)，端口 $BackendPort"

Write-Host '[deploy-local] 启动前端'
Push-Location $webDir
try {
  $frontend = Start-Process -FilePath 'cmd.exe' -ArgumentList @('/c', 'npm run dev -- --port', "$FrontendPort") -WorkingDirectory $webDir -PassThru
} finally { Pop-Location }
Write-Host "[deploy-local] 前端 PID=$($frontend.Id)，端口 $FrontendPort"
Write-Host "[deploy-local] 访问 http://127.0.0.1:$FrontendPort/web/courseSchedulingWeb/（或 Vite 提示地址）"
Write-Host '[deploy-local] 按 Ctrl+C 或关闭两个进程窗口即可停止'
