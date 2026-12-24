Deployment releases currently accumulate indefinitely. The investigation found 298 retained JARs occupying 22.35 GB, of which 296 appeared obsolete.

After each successful deployment, have the Windows launcher (`scripts/restart-test.ps1`) retain the latest successfully activated application JAR and automatically remove obsolete release JARs. Do not keep older JARs solely for rollback.

The application and persistent agent service can legitimately use different releases. Protect JARs required by the running or retiring application, the agent service, a pending handover or recovery from an interrupted upgrade. Remove an older protected JAR once its final consumer has exited and the deployment state confirms that it is no longer needed.

Perform cleanup within the existing deployment ownership and serialization boundaries. Defer cleanup when ownership is uncertain. Delete only recognized release JARs inside the managed release directory. Preserve application logs, service logs, receipts and unrelated files. If an obsolete JAR is locked or temporarily inaccessible, log a diagnostic and retry deletion during a later cleanup without failing an otherwise successful deployment.

Test ordinary and repeated deployments, agent upgrades, failed activation and interrupted handover recovery. Update the deployment documentation to explain retention.