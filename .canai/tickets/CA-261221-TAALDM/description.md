## Purpose

Extend the Dashboard with historical CPU and memory measurements so users can evaluate resource consumption, identify periods of high load and make informed decisions about agent parallelism and resource capacity.

Provide a useful long-term benchmark while avoiding gigabytes of accumulated resource recordings.

## Existing infrastructure

Canai already has a global Metrics page. `MetricsSampler` collects measurements independently of page visits, and `MetricsService` currently samples every five seconds with a six-hour rolling history in memory. `MachineProbe` measures machine-wide CPU and physical memory usage. The sampler also collects running agent counts and resource lease occupancy.

The board Dashboard already supports historical reporting, UTC time ranges from 15 minutes to one year, custom periods and manually refreshed snapshots.

Reuse the existing measurement infrastructure wherever compatible with the decisions below. Preserve the live Metrics page and its bounded in-memory history.

## Dashboard

Add a compact, responsive resource history section following the existing Dashboard styling and ui-design conventions.

- Display average and observed peak CPU and memory usage over the selected period, with historical trends.
- Express CPU usage in equivalent logical cores and percentage of available capacity. Express memory usage in GB and percentage of physical memory, consistent with the Metrics page.
- Use the existing Dashboard period selector and snapshot refresh behaviour.
- Clearly identify the measurement scope, available historical resolution and incomplete coverage.
- Distinguish unavailable measurements from genuine zero values. Leave gaps where measurements are missing.
- Preserve existing Dashboard statistics, filters, execution inspection and CSV export behaviour.

## Collection and storage

Separate measurement frequency from historical storage resolution. Collect measurements while Canai is running, independently of whether a Dashboard is open.

Persist compact numerical summaries in local runtime storage. Maintain sufficient information to calculate accurate averages and observed peaks across reporting periods. Account for differing numbers of valid measurements when combining summaries.

Automatically expire historical data according to the selected retention policy. Avoid indefinite accumulation of individual readings and unnecessary duplication across boards.

Loading a long reporting period must use the available summaries efficiently. Historical collection and maintenance must remain observational and must not interfere with agent execution, resource scheduling or normal board operations.

Preserve historical measurements across restarts and make missing coverage visible. Do not fabricate historical data for periods before collection began or while Canai was unavailable.

## Storage considerations

The following estimates assume continuous operation and approximately 128 bytes per combined summary, before filesystem overhead. Actual consumption depends on the selected measurements and storage format.

| Historical resolution | Estimated retained storage |
|---|---:|
| Hourly summaries for one year | 1.1 MB |
| Minute summaries for 30 days and hourly summaries for one year | 6.6 MB |
| Minute summaries for one year | 67 MB |

For comparison, retaining every five-second reading at the same record size would consume approximately 807 MB annually. More extensive benchmarking may increase summary sizes. Verify actual storage consumption using the selected format.

## Open questions

1. **Sampling frequency.** Should historical measurements use one-second intervals (3,600 per hour), the existing five-second intervals (720 per hour), or ten-second intervals (360 per hour)? Five seconds is recommended for balancing monitoring overhead and detection of short-lived activity. The persisted summary resolution can remain independent of this choice.

2. **Historical retention.** Should Canai retain hourly summaries for one year, minute summaries for 30 days alongside hourly summaries for one year, or minute summaries for the entire year? The combined 30-day and one-year approach is recommended for balancing recent detail and storage consumption.

3. **Benchmark depth.** Should the Dashboard provide basic CPU and memory averages and peaks, extended measurements including CPU saturation, running agents, occupied resource leases and waiting agents, or comparative measurements grouped by concurrent agent count? Extended measurements are recommended because the existing sampler already collects relevant activity data. Comparative measurements require additional aggregation and storage.

4. **Measurement scope.** Should resource history represent the entire machine across all boards, machine-wide consumption during the selected board's activity periods, or consumption attributed specifically to that board's processes? Machine-wide history stored once globally is recommended for capacity planning. Restricting measurements to board activity periods still includes unrelated workloads. True board-specific attribution requires additional process tracking.