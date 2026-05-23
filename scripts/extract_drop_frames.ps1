# 집중도 하락 시점의 JPG 프레임 추출 스크립트
# 로그 JSON에서 score가 급락하거나 DISTRACTED/ABSENT 상태로 전환되는 시점의 프레임을 식별합니다.

param(
    [string]$LogFolder,
    [string]$OutputFolder
)

$jsonFile = Get-ChildItem $LogFolder -Filter "gaze_log_*.json" | Select-Object -First 1
$videoDir = Get-ChildItem $LogFolder -Directory -Filter "video_sequence_*" | Select-Object -First 1

if (-not $jsonFile -or -not $videoDir) {
    Write-Host "오류: JSON 로그 또는 영상 폴더를 찾을 수 없습니다." -ForegroundColor Red
    exit 1
}

Write-Host "=== 분석 시작 ===" -ForegroundColor Cyan
Write-Host "로그: $($jsonFile.FullName)"
Write-Host "영상: $($videoDir.FullName)"

# JSON Lines 파싱
$lines = Get-Content $jsonFile.FullName
$frames = @()

foreach ($line in $lines) {
    $obj = $line | ConvertFrom-Json
    if ($obj.type) { continue }  # session_start, session_end 스킵
    $frames += [PSCustomObject]@{
        Timestamp  = $obj.timestamp
        Score      = $obj.score
        State      = $obj.state
        FrameIndex = $obj.frame_index
    }
}

Write-Host "총 프레임 수: $($frames.Count)" -ForegroundColor Green

# 집중도 하락 시점 탐지 기준:
# 1) 점수가 직전 5프레임 평균 대비 15점 이상 급락한 시점
# 2) 상태가 FOCUSED -> DISTRACTED 또는 FOCUSED -> ABSENT로 전환된 시점
# 3) 동일 시점이 너무 많으면 최소 30프레임(약 3초) 간격으로 필터링

$dropFrames = @()
$prevState = ""
$windowSize = 5

for ($i = $windowSize; $i -lt $frames.Count; $i++) {
    $current = $frames[$i]
    $prev = $frames[$i - 1]
    
    # 기준 1: 이동평균 대비 급락
    $windowScores = ($frames[($i - $windowSize)..($i - 1)]) | ForEach-Object { $_.Score }
    $avgScore = ($windowScores | Measure-Object -Average).Average
    $scoreDrop = $avgScore - $current.Score
    
    # 기준 2: 상태 전환
    $stateTransition = ($prev.State -eq "FOCUSED" -or $prev.State -eq "CALIBRATING") -and 
                       ($current.State -eq "DISTRACTED" -or $current.State -eq "ABSENT")
    
    if ($scoreDrop -ge 15 -or $stateTransition) {
        $dropFrames += [PSCustomObject]@{
            FrameIndex = $current.FrameIndex
            Score      = $current.Score
            ScoreDrop  = [math]::Round($scoreDrop, 1)
            State      = $current.State
            PrevState  = $prev.State
            Reason     = if ($stateTransition -and $scoreDrop -ge 15) { "급락+전환" } 
                         elseif ($stateTransition) { "상태전환" } 
                         else { "점수급락" }
        }
    }
    $prevState = $current.State
}

Write-Host "감지된 하락 이벤트 (필터 전): $($dropFrames.Count)개" -ForegroundColor Yellow

# 최소 30프레임 간격으로 중복 제거 (연속된 하락은 첫 시점만 선택)
$filtered = @()
$lastIdx = -100
foreach ($f in $dropFrames) {
    if ($f.FrameIndex - $lastIdx -ge 30) {
        $filtered += $f
        $lastIdx = $f.FrameIndex
    }
}

Write-Host "최종 선별된 하락 시점: $($filtered.Count)개" -ForegroundColor Green

# 출력 폴더 생성
if (-not (Test-Path $OutputFolder)) {
    New-Item -ItemType Directory -Path $OutputFolder -Force | Out-Null
}

# 해당 프레임의 JPG 파일 복사
$copied = 0
foreach ($f in $filtered) {
    $frameFileName = "frame_{0:D5}.jpg" -f $f.FrameIndex
    $srcFile = Join-Path $videoDir.FullName $frameFileName
    
    if (Test-Path $srcFile) {
        $destName = "drop_{0:D5}_score{1}_{2}.jpg" -f $f.FrameIndex, $f.Score, $f.Reason
        $destFile = Join-Path $OutputFolder $destName
        Copy-Item $srcFile $destFile -Force
        $copied++
        Write-Host "  [$($f.Reason)] 프레임 #$($f.FrameIndex) | 점수: $($f.Score) | 하락폭: $($f.ScoreDrop) | $($f.PrevState)->$($f.State)" -ForegroundColor White
    }
}

Write-Host ""
Write-Host "=== 완료: ${copied}개 프레임을 $OutputFolder 에 추출했습니다. ===" -ForegroundColor Cyan

# 요약 CSV 저장
$csvPath = Join-Path $OutputFolder "_drop_summary.csv"
$filtered | Select-Object FrameIndex, Score, ScoreDrop, State, PrevState, Reason | Export-Csv $csvPath -NoTypeInformation -Encoding UTF8
Write-Host "요약 CSV: $csvPath" -ForegroundColor Green
