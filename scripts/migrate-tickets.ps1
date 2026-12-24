param(
    [Parameter(Mandatory)][ValidateSet("migrate", "verify", "rollback")][string]$Mode,
    [Parameter(Mandatory)][string]$Board,
    [Parameter(Mandatory)][string]$Jar
)
$ErrorActionPreference = "Stop"
$main = "org.tubalabs.canai.board.ticket.persistence.files.TicketMigration"
& java "-Dloader.main=$main" -cp $Jar org.springframework.boot.loader.launch.PropertiesLauncher $Mode $Board
exit $LASTEXITCODE
