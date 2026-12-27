<#
.SYNOPSIS
  로컬 MySQL의 스키마를 비운다. 앱을 다시 켜면 Flyway가 마이그레이션을 처음부터 적용한다.

.DESCRIPTION
  개발용 docker compose의 MySQL 컨테이너(food-logistics-mysql) 안의 데이터베이스를 지우고 다시 만든다.
  로컬 전용이다. 아래 경우에는 아무것도 지우지 않고 멈춘다.
    - .env의 SPRING_PROFILES_ACTIVE가 prod 이다.
    - .env의 SPRING_DATASOURCE_URL이 이 컴퓨터(localhost, 127.0.0.1, mysql 컨테이너)를 가리키지 않는다.
    - MySQL 컨테이너가 실행 중이 아니다.
  지우기 전에 데이터베이스 이름을 직접 입력해 확인한다. -Yes를 주면 입력을 건너뛴다.

.PARAMETER Yes
  확인 입력을 건너뛴다.

.PARAMETER RestartApp
  초기화 뒤 docker compose의 app 컨테이너를 다시 시작한다. IDE에서 앱을 켜는 경우에는 쓰지 않는다.

.EXAMPLE
  .\scripts\reset-local-db.ps1
.EXAMPLE
  .\scripts\reset-local-db.ps1 -Yes -RestartApp
#>
param(
    [switch]$Yes,
    [switch]$RestartApp
)

$ErrorActionPreference = 'Stop'
$ContainerName = 'food-logistics-mysql'
$RepoRoot = Split-Path -Parent $PSScriptRoot
$EnvFile = Join-Path $RepoRoot '.env'

function Stop-Reset([string]$Message) {
    Write-Host "중단: $Message" -ForegroundColor Red
    exit 1
}

# .env 읽기 (KEY=VALUE, 주석과 빈 줄 제외)
if (-not (Test-Path $EnvFile)) {
    Stop-Reset ".env가 없습니다. .env.example을 복사해 만든 뒤 다시 실행하세요."
}
$config = @{}
foreach ($line in Get-Content $EnvFile -Encoding UTF8) {
    if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$') {
        $config[$Matches[1]] = $Matches[2].Trim('"').Trim("'")
    }
}

$database = if ($config['MYSQL_DATABASE']) { $config['MYSQL_DATABASE'] } else { 'food_logistics' }
$user = if ($config['MYSQL_USER']) { $config['MYSQL_USER'] } else { 'food_user' }
$rootPassword = $config['MYSQL_ROOT_PASSWORD']
$profile = $config['SPRING_PROFILES_ACTIVE']
$datasourceUrl = $config['SPRING_DATASOURCE_URL']

# 안전 장치: 운영 프로필이나 다른 컴퓨터의 DB는 건드리지 않는다.
if ($profile -eq 'prod') {
    Stop-Reset "SPRING_PROFILES_ACTIVE가 prod 입니다. 이 스크립트는 로컬 개발용입니다."
}
if ($datasourceUrl -and $datasourceUrl -notmatch '^jdbc:mysql://(localhost|127\.0\.0\.1|mysql)(:\d+)?/') {
    Stop-Reset "SPRING_DATASOURCE_URL이 이 컴퓨터의 MySQL이 아닙니다: $datasourceUrl"
}
if (-not $rootPassword) {
    Stop-Reset ".env에 MYSQL_ROOT_PASSWORD가 없습니다."
}
if ($database -notmatch '^[A-Za-z0-9_]+$' -or $user -notmatch '^[A-Za-z0-9_]+$') {
    Stop-Reset "MYSQL_DATABASE와 MYSQL_USER는 영문, 숫자, 밑줄만 쓸 수 있습니다."
}

# MySQL 컨테이너가 실행 중이어야 한다.
$running = docker inspect -f '{{.State.Running}}' $ContainerName 2>$null
if ($LASTEXITCODE -ne 0 -or $running -ne 'true') {
    Stop-Reset "$ContainerName 컨테이너가 실행 중이 아닙니다. 'docker compose up -d mysql'로 먼저 켜세요."
}

Write-Host "컨테이너 $ContainerName 의 데이터베이스 '$database' 를 지우고 다시 만듭니다." -ForegroundColor Yellow
Write-Host "로컬 데이터가 모두 사라집니다." -ForegroundColor Yellow
if (-not $Yes) {
    $answer = Read-Host "계속하려면 데이터베이스 이름($database)을 입력하세요"
    if ($answer -ne $database) {
        Stop-Reset "입력이 달라 취소했습니다."
    }
}

$sql = "DROP DATABASE IF EXISTS ``$database``; " +
       "CREATE DATABASE ``$database`` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; " +
       "GRANT ALL PRIVILEGES ON ``$database``.* TO '$user'@'%';"

docker exec -e "MYSQL_PWD=$rootPassword" $ContainerName mysql -uroot -e $sql
if ($LASTEXITCODE -ne 0) {
    Stop-Reset "데이터베이스를 다시 만들지 못했습니다. 위 오류를 확인하세요."
}
Write-Host "초기화했습니다. 앱을 켜면 Flyway가 마이그레이션을 처음부터 적용합니다." -ForegroundColor Green

if ($RestartApp) {
    Push-Location $RepoRoot
    try {
        docker compose restart app
    } finally {
        Pop-Location
    }
}
