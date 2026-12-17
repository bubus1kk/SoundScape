param([Parameter(Mandatory)][string]$Workdir)
$ErrorActionPreference='Stop'
$Workdir=(Resolve-Path -LiteralPath $Workdir).Path
$id='ss-network-data-close'
if (-not (Select-String -LiteralPath (Join-Path $Workdir 'supabase/config.toml') -Quiet -Pattern '^project_id = "ss-network-data-close"$')) { throw 'Unexpected fixture project.' }
if (-not (& docker port "supabase_kong_$id" 8000/tcp | Select-String ':55321$')) { throw 'Unexpected fixture gateway.' }
$status=@{}
& supabase --workdir $Workdir status -o env 2>$null | ForEach-Object {
    if ($_ -match '^([A-Z_]+)=(.*)$') { $status[$Matches[1]]=$Matches[2].Trim('"') }
}
if ($LASTEXITCODE -or $status.API_URL -notin @('http://127.0.0.1:55321','http://localhost:55321') -or
    $status.PUBLISHABLE_KEY -notmatch '^sb_publishable_' -or -not $status.SERVICE_ROLE_KEY) {
    throw 'Expected isolated loopback status and local credentials.'
}
$db="supabase_db_$id"
$count=& docker exec $db psql -X -U postgres -d postgres -Atc 'select count(*) from supabase_migrations.schema_migrations'
if ($LASTEXITCODE -or $count -ne '22') { throw 'The CLOSE fixture requires 22 applied migrations.' }
$supabaseSource=Join-Path (Split-Path $PSScriptRoot -Parent) 'supabase'
$seed=Join-Path $supabaseSource 'fixtures/network_data_close_seed.sql'
$providerFixture=Join-Path $supabaseSource 'tests/integration/network_data_close_providers.ts'
Get-Content -Raw -LiteralPath $seed |
    & docker exec -i $db psql -X -U postgres -d postgres -v ON_ERROR_STOP=1
if ($LASTEXITCODE) { throw 'Synthetic catalog setup failed.' }
$headers=@{apikey=$status.SERVICE_ROLE_KEY; Authorization=('Bearer ' + $status.SERVICE_ROLE_KEY)}
foreach ($account in @(
    @{name='owner';role='USER'}, @{name='other';role='USER'}, @{name='generator';role='USER'},
    @{name='editor';role='EDITOR'}, @{name='admin';role='ADMIN'}, @{name='publisher';role='ADMIN';entitled=$true}
)) {
    $email='network-data-close-' + $account.name + '@example.com'
    $body=@{email=$email;password='Local-Close-Fixture-Only-56';email_confirm=$true
        app_metadata=@{soundscape_editorial_owner=($account.entitled -eq $true)}} | ConvertTo-Json -Compress
    $options=@{SkipHttpErrorCheck=$true;Uri=($status.API_URL+'/auth/v1/admin/users');Method='Post'
        Headers=$headers;ContentType='application/json';Body=$body;MaximumRedirection=0}
    $reply=Invoke-WebRequest @options
    if ($reply.StatusCode -notin @(200,201,422)) { throw "Failed to prepare role $($account.name)." }
    $role=$account.role
    $sql="update public.profiles p set role_code='$role' from auth.users u where u.id=p.id and u.email='$email';"
    $updated=& docker exec $db psql -X -U postgres -d postgres -v ON_ERROR_STOP=1 -c $sql
    if ($LASTEXITCODE -or $updated -notcontains 'UPDATE 1') { throw 'Synthetic role setup failed.' }
}
foreach ($function in 'v1-generate-playlist','v1-search','v1-search-tracks') {
    $worker=Join-Path $Workdir ("supabase/functions/" + $function)
    $actual=(Resolve-Path -LiteralPath $worker).Path
    if ($actual -ne [IO.Path]::GetFullPath($worker)) { throw 'Unexpected worker path.' }
    Copy-Item -LiteralPath $providerFixture -Destination (Join-Path $actual 'close_providers.fixture.ts') -Force
    $entry=Join-Path $actual 'index.ts'
    $text=Get-Content -Raw -LiteralPath $entry
    $line="import { installNetworkDataCloseFixtures } from './close_providers.fixture.ts';"
    $wrapImport = "import { markNetworkDataCloseFixture } from './close_providers.fixture.ts';"
    if (-not $text.Contains($line)) {
        $text = $line + [Environment]::NewLine + 'installNetworkDataCloseFixtures();' +
            [Environment]::NewLine + $text
    }
    if (-not $text.Contains($wrapImport)) {
        if (-not $text.Contains('export default {')) { throw 'Unexpected Edge entry point.' }
        $text = $wrapImport + [Environment]::NewLine + $text.Replace('export default {','const closeHandler = {') +
            [Environment]::NewLine + 'export default markNetworkDataCloseFixture(closeHandler);'
    }
    if ($function -eq 'v1-generate-playlist') {
        # The Edge sandbox's Deno.env API is read-only. Configure a dummy provider
        # credential only in this disposable source copy. The HTTP fixture handles it.
        $text = $text.Replace("Deno.env.get('GIGACHAT_AUTH_KEY')", "'network-data-close-fixture'")
        $text = $text.Replace("Deno.env.get('GIGACHAT_MODEL')", "'GigaChat-2-Pro'")
    }
    Set-Content -LiteralPath $entry -Encoding utf8 -NoNewline -Value $text
}
& docker restart "supabase_edge_runtime_$id" | Out-Null
if ($LASTEXITCODE) { throw 'Could not reload isolated Edge runtime.' }

# Empty bodies fail validation before provider instructions are issued. The marker
# proves that each provider-dependent route loads the fixture before tests start.
foreach ($route in 'v1-generate-playlist','v1-search','v1-search-tracks') {
    $options=@{SkipHttpErrorCheck=$true;Uri=($status.API_URL+'/functions/v1/'+$route);Method='Post'
        Headers=@{apikey=$status.PUBLISHABLE_KEY};ContentType='application/json';Body='{}'
        MaximumRedirection=0;TimeoutSec=20}
    $reply=$null
    for ($attempt=0; $attempt -lt 12; $attempt++) {
        $reply=Invoke-WebRequest @options
        if ($reply.Headers['x-close-provider-fixture'] -contains 'network-data-close') { break }
        if ($reply.StatusCode -notin @(502,503,504)) { break }
        Start-Sleep -Seconds 1
    }
    if ($reply.Headers['x-close-provider-fixture'] -notcontains 'network-data-close') {
        throw "Missing provider guard at $route (HTTP $($reply.StatusCode))."
    }
    "$route provider guard confirmed"
}
