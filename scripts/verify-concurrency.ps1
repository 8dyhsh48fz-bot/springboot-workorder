param(
    [string]$BaseUrl = 'http://localhost:8080',
    [int]$Concurrency = 10
)

$ErrorActionPreference = 'Stop'

function Login([string]$Username, [string]$Password) {
    $resp = Invoke-RestMethod -Method Post -Uri "$BaseUrl/users/login" `
        -ContentType 'application/json' `
        -Body (@{ username = $Username; password = $Password } | ConvertTo-Json)
    return $resp.data.token
}

$applicantToken = Login 'applicant' '123456'
$approverToken = Login 'approver' '123456'

$created = Invoke-RestMethod -Method Post -Uri "$BaseUrl/work-orders" `
    -Headers @{ Authorization = "Bearer $applicantToken" } `
    -ContentType 'application/json' `
    -Body (@{
        title       = '并发 CAS 实测工单'
        description = '验证并发审批仅允许一次成功'
        category    = '设备'
        location    = '机房A'
        priority    = 'HIGH'
    } | ConvertTo-Json)

$orderId = $created.data.id
Write-Host "Created workOrder id=$orderId, launching $Concurrency concurrent approve requests..."

$jobs = 1..$Concurrency | ForEach-Object {
    Start-Job -ScriptBlock {
        param($url, $token, $id)
        try {
            $r = Invoke-WebRequest -Method Post -Uri "$url/work-orders/$id/approve" `
                -Headers @{ Authorization = "Bearer $token" } `
                -ContentType 'application/json' -Body '{"remark":"并发压测"}' -UseBasicParsing
            return [int]$r.StatusCode
        } catch {
            if ($_.Exception.Response) {
                return [int]$_.Exception.Response.StatusCode
            }
            return 0
        }
    } -ArgumentList $BaseUrl, $approverToken, $orderId
}

$codes = $jobs | Wait-Job | Receive-Job
$jobs | Remove-Job

$codes | Group-Object | ForEach-Object {
    Write-Host ("HTTP {0}: {1} requests" -f $_.Name, $_.Count)
}

$logs = Invoke-RestMethod -Method Get -Uri "$BaseUrl/work-orders/$orderId/logs" `
    -Headers @{ Authorization = "Bearer $approverToken" }
Write-Host ("Total audit logs for order {0}: {1} (expected 2: create + 1 approve)" -f $orderId, $logs.data.Count)
