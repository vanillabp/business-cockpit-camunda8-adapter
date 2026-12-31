![VanillaBP](./readme/vanillabp-headline.png)

# VanillaBP Business Cockpit adapter for Camunda 8

[![Apache License V.2](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](./LICENSE)

Spring Boot [![Coverage](https://img.shields.io/badge/dynamic/regex?url=https%3A%2F%2Fvanillabp.github.io%2Fbusiness-cockpit-camunda8-adapter%2Fspring-boot-report%2Findex.html&search=Total.*%3F.([0-9]%2B)[^0-9]*%3F%25&replace=%241%25&flags=m&label=Coverage&color=green&cacheSeconds=60)](https://vanillabp.github.io/business-cockpit-camunda8-adapter/spring-boot-report)<br>
Quarkus [![Coverage](https://img.shields.io/badge/dynamic/regex?url=https%3A%2F%2Fvanillabp.github.io%2Fbusiness-cockpit-camunda8-adapter%2Fquarkus-report%2Findex.html&search=Total.*%3F.([0-9]%2B)[^0-9]*%3F%25&replace=%241%25&flags=m&label=Coverage&color=green&cacheSeconds=60)](https://vanillabp.github.io/business-cockpit-camunda8-adapter/quarkus-report)

This repository holds the [VanillaBP Business Cockpit](https://github.com/vanillabp/business-cockpit)
integration for [Camunda 8](https://camunda.com/platform/), built as an extension of
[VanillaBP](https://www.vanillabp.io) Version 2. The cockpit shows user tasks and business cases to
business staff, and to do that it has to learn what happens inside the workflow engine. This
adapter is the half that runs in the workflow application: it injects execution and task listeners
into the deployed models, serves the listener jobs the cluster hands out, asks the application for
the business details of what it saw, and sends the result to the cockpit server.

1. [Status](#status)<br>
   What runs today and what is still a snapshot.
2. [What is here today](#what-is-here-today)<br>
   The published modules and what each one holds.
3. [How it is put together](#how-it-is-put-together)<br>
   The module layout and how the extension joins each platform.
4. [A suspended workflow](#a-suspended-workflow)<br>
   How the cockpit learns that a cluster suspended a process instance.
5. [Release lines](#release-lines)<br>
   Why there is one release per Camunda 8 minor, and which pins an application may need.
6. [Building](#building)<br>
   How to build and test locally.
7. [Test coverage](#test-coverage)<br>
   Where the coverage reports are and where the build breaks.
8. [What CI runs](#what-ci-runs)<br>
   The workflows and the checks of a pull request.
9. [Noteworthy & Contributors](#noteworthy--contributors)<br>
   Who develops VanillaBP.
10. [License](#license)<br>
    The license of the code.

## Status

The extension is here and it runs, on Spring Boot and on Quarkus, against a real cluster. It builds
on the extension SPI of `adapter-platform-integration` and on the cockpit's `extensions-commons`
module, both of which are still snapshots, so this repository publishes snapshots too.

The Version 1 adapter is still where it always was, as `adapters/camunda8` of the
[business-cockpit](https://github.com/vanillabp/business-cockpit) repository, and it stays there
until the cockpit switches to VanillaBP 2. Nothing of it was moved here: this repository starts from
the extension, so its history never carries the Version 1 shape. What it does carry is Version 1's
task listeners, byte for byte except for their retries, because an application which upgrades has to
keep the process version its workflows are running on ([decision 4](./DECISIONS.md)). The retries
changed together with VanillaBP's own listeners, so they cost no version of their own
([decision 5](./DECISIONS.md)). The start events are the one deliberate difference, and
[decision 1](./DECISIONS.md) says why.

## What is here today

Four published modules and the machinery around them:

|        Module        |                    Artifact                    |                                                    What is in it                                                    |
|----------------------|------------------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| `core`               | `businesscockpit-camunda8-adapter`             | the listeners written into a model, the workers serving their jobs, and the bridge answering what the cockpit reads |
| `spring-boot`        | `businesscockpit-camunda8-adapter-spring-boot` | the auto-configuration and one bridge bean per configured adapter id                                                |
| `quarkus/runtime`    | `businesscockpit-camunda8-adapter-quarkus`     | the same beans as CDI producers                                                                                     |
| `quarkus/deployment` | `…-quarkus-deployment`                         | the build steps of that extension, and the test booting it against a cluster                                        |

[`GAPS.md`](./GAPS.md) holds the questions the cockpit asks a workflow engine which Camunda 8 has no
answer for on at least one of the release lines built here. What this extension decided to do about
such a gap is in [`DECISIONS.md`](./DECISIONS.md), and each entry names the decision it belongs to.

Beside them stands the machinery. `test-coverage-report` measures each platform separately, and its
`coverage-gate` breaks the build below 85 %. Then there are the six GitHub Actions workflows
described under [What CI runs](#what-ci-runs), the release-line machinery both of the sections below describe, the formatting rules every VanillaBP
repository shares, and the license and notice files.

What the integration tests of both platforms need comes from two published artifacts rather than from
a module here. The Camunda 8 cluster is `camunda8-adapter-test-support`, published by the VanillaBP
Camunda 8 adapter per release line, so the tests of a line meet the cluster that line was built for.
The cockpit server they report to is `extensions-commons-test-support`, published by the Business
Cockpit and shared with its other extension repositories.

Absent before 8.10, and not as an empty placeholder:

- The `cancel` execution listener at the process. Camunda 8 gained it with 8.10, so a build of that
  line writes it and a cancelled case reaches the cockpit as cancelled. A build of line 8.8 or 8.9
  has nothing to write it with, and a cancelled case stays open in the cockpit with its task list
  emptied. See [decision 11](./DECISIONS.md) and [GAPS.md](./GAPS.md).

## How it is put together

The module layout is the one every VanillaBP adapter repository uses: `core` for everything that
needs neither Spring nor Quarkus, `spring-boot` and `quarkus/runtime` plus `quarkus/deployment` for
the glue that registers the extension with each platform, and `test-coverage-report` for the
per-platform coverage measurement. The artifacts keep the repository name as their prefix, so
`businesscockpit-camunda8-adapter` is the core and `businesscockpit-camunda8-adapter-spring-boot` is
what a Spring Boot application depends on. The prefix keeps a jar of this repository apart from
the jar of the VanillaBP Camunda 8 adapter it plugs into. Version 1 did not make that distinction.

`core` compiles against the cockpit's `extensions-commons`, the extension SPI and the CORE artifact
of the VanillaBP Camunda 8 adapter. That last one names the processing context this extension is
wired with, brings the Camunda client, and hands out the client of each configured adapter id. No
platform integration is a dependency of `core`, and that is deliberate: a module which compiled
against one would stop proving that it needs neither.

Which cluster a pipeline call belongs to is the adapter's word. `Camunda8ProcessingContext` names the
adapter id and the workflow module of the run, so the workers of a module are opened per cluster, and the
identifiers in a model are read as the ones that cluster will know. Neither is worked out here by trying
what every configured adapter would call a process.

A search which finds nothing is silence and not an ending. An exporter which runs behind the engine
writes the searchable storage. So a task or a case born a moment ago is missing from a search in the
same way as one which ended, and nothing in the bridge can tell the two apart. Every empty
answer of the three `…OfAggregate` methods therefore carries a line in the log naming both readings,
which is what [decision 8](./DECISIONS.md) asks for. It is a warning where the application itself asks, and a
debug line while an entry of the outbox waits and asks again. A report is dropped, a read is answered with
nothing, the cockpit keeps what it stored before, and no task of that case ends because of it. Ends
reach the cockpit through this extension's own listeners. A user-task id which is no key this cluster
could ever have handed out is the one clear answer among them: nothing is searched for it, and it
gets a debug line rather than a warning.

What the extension writes into a model, what its workers do with the jobs that produces and what it
reads back is documented for users in the
[wiki](https://github.com/vanillabp/business-cockpit-camunda8-adapter/wiki).

The extension reads one configuration key of its own,
`vanillabp.adapters.<id>.cockpit.suspension-check-interval`, see
[A suspended workflow](#a-suspended-workflow). Everything else it needs comes from a key of the
Camunda 8 adapter. Its workers are set up as the adapter is told for the workflow module: the lock is
the adapter's `job-timeout` (`Camunda8ClientFactory#getJobTimeoutResolver`), and the other settings,
such as `max-jobs-active`, `job-lease` and `name`, come from
`Camunda8ClientFactory#getWorkerSettingsResolver`. A value written for a workflow or a task does not
reach them, because it is about a method of the application. The adapter opens the workers and counts
them against the connection pool and the shutdown grace. Line 8.8 waits for
the cluster as long as the adapter's `workflow-visibility-timeout` says. The Camunda 8 adapter's
Spring Boot jar describes those keys, and the keys below `vanillabp.cockpit` belong to the
cockpit's `extensions-commons`, and its Spring Boot jar describes them.

The one key of its own stands at the adapter id, because the check runs once per cluster. It
cannot stand below `vanillabp.cockpit`: `extensions-commons` reads that section and refuses a key
it does not know there. Both platform modules bind the key as text, and the core reads it, so a
wrong value gets the same message on both. A `cockpit` section at an adapter id of another type
ends the start, because nobody would read it. The core announces the key to `extensions-commons`
(`Camunda8CockpitKeys`, named in `META-INF/services` of the core jar). So the neutral half refuses
the key at a workflow module, a workflow or a task, and a typo of it, with a message which names
the key at the adapter. The platform's own check of the keys below an adapter id leaves this key
alone, because it refuses only what another adapter type names. This extension reads none of the Camunda 8 adapter's keys itself. The Spring Boot jar ships no configuration metadata
for the key. The metadata format has no way to describe a key below a map entry such as an adapter
id, so an IDE does not offer it. The wiki page about configuration describes it.

## A suspended workflow

A cluster of the 8.10 line can suspend a process instance, over REST and in Operate. While it is
suspended, nobody can complete one of its tasks. The cluster tells no client about a suspension or
a resumption: no listener runs, and no job is created. The search shows it. The instance gets the
state `SUSPENDED` and a `suspendedDate`, and both go away on the resumption. So the cockpit can
only show a suspension if this extension asks, and `Camunda8SuspensionCheck` does that:

1. Once an hour, one search per adapter id and tenant: every suspended instance of the processes
   this extension wired, page by page.
2. The result is compared with the set of the run before. A new instance was suspended, and its
   `suspendedDate` is the moment reported. Every node therefore reports the same moment.
3. An instance which left the set was resumed or has ended. One search by all their keys says
   which. An ended instance gets no report, and the cockpit keeps the mark on an entry which ended
   while it was suspended.
4. Only where something changed, three more searches follow, each for all changed instances at
   once: their open user tasks, the variable with the workflow aggregate's id, and the audit log.

A run without a change costs one request per adapter id and tenant, plus one per thousand
suspended instances. With changes it costs at most four more, plus one per thousand changed
instances each. The numbers measured against `camunda/camunda:8.10.7` are in
decision 36 in the repository's DECISIONS.md.

The interval is `vanillabp.adapters.<id>.cockpit.suspension-check-interval`, one hour by default.
It takes an ISO-8601 duration only, such as `PT30M`, like every key of the Business Cockpit which
holds a time. `PT0S` switches the check off. A bare number, a short form like `30m`, a bare `0` and
a negative value end the start. The message shows the ISO form of what was probably meant: for
`3600000` it shows `PT1H` (milliseconds) and `PT1000H` (seconds), `PT1H` for `1h`, and `PT0S` for
`0`. See decision 41 in the repository's DECISIONS.md. An empty value ends the start as well, on
Spring Boot and on Quarkus, and the message names the default `PT1H`. To keep the default, leave the
key out. See decision 43 in the repository's DECISIONS.md.
The start says in one line how often each cluster is asked.

Only the instance which is suspended itself is reported. A process instance started by a call
activity is not suspended with its caller, and its tasks can still be worked on. A suspended
instance which is a case of its own is reported as a suspended workflow too. A suspended step of
another case is not, because that case still runs.

Who suspended or resumed the instance comes from the cluster's audit log. It is the `actorId` of
the youngest successful `SUSPEND` or `RESUME` entry, and it goes out as the initiator of the
report, which the cockpit shows as `suspendedBy`. The audit log is on by default, but it has
entries only for authenticated requests. A cluster with an unprotected API writes none. Without an
entry nobody is named, and an activation carries the time of the run instead of the moment of the
resumption.

The set of the run before lives in memory. The first run after a start reports every suspended
instance again, which the cockpit takes as a repetition. It also reads the audit log of the last
day for resumptions, so a resumption during a restart is not lost where the cluster has an audit
log. Every node of the application runs the check. The cockpit takes a second report of the same
suspension as a repetition and keeps the first moment.

A suspension shows at once where somebody tries to answer a task of a suspended instance. The
Camunda 8 adapter recognises that refusal and throws `io.vanillabp.spi.process.WorkflowSuspendedException`
to the application, or lets the outbox entry wait. Just before that, VanillaBP tells this extension.
`Camunda8CockpitWiring#workflowFoundSuspended` hands the instance to `Camunda8SuspensionCheck#foundSuspended`,
which reports it on the thread of the check, the same way a run would and with the same event id.
It asks for the state of the instance first and reports nothing if it runs again. An instance it
knows already costs nothing, which matters because a waiting outbox entry is reported every 30
seconds. The next run then finds the instance known. This also works with the interval set to `0`,
but then a resumption is never seen. A suspension which nobody runs into still shows at most one
interval late. Lines 8.8 and 8.9 ask nothing: their clusters cannot suspend, and
`Camunda8SuspendedInstances` is the class per line. See gap 6 in [GAPS.md](./GAPS.md) and
[decision 37](./DECISIONS.md).

## Release lines

A Camunda 8 cluster upgrade is expensive, and it costs the organization more than it costs the
technology, so users sit on different minors at the same time. Camunda support accepts a client
against a cluster of the same minor version, and against one minor version newer while an upgrade
is under way. A cluster older than the client is not covered. So a build fits a cluster of the
minor version it was compiled against. One artifact cannot serve every minor. That is why the
[VanillaBP Camunda 8 adapter](https://github.com/vanillabp/camunda8-adapter)
is published once per Camunda 8 minor, with the minor in the version.

This repository follows that scheme, and it has to. The extension compiles against the adapter's
core and gets the Camunda client through it, so a build of this repository fits the cluster of the
adapter build it was compiled against. When the application starts, that adapter compares the
cluster with the client and writes an INFO, WARN or ERROR line. It never stops the start. That is
decision 90 of the adapter. The extension adds no check of its own. A line here means the same
thing it means there:

|  Channel   |        Version        | Camunda 8 adapter line |          Client and cluster           |
|------------|-----------------------|------------------------|---------------------------------------|
| bugfix     | `1.x.y-8.8`           | `-8.8`                 | the adapter's 8.8 pin                 |
| bugfix     | `1.x.y-8.9`           | `-8.9`                 | the adapter's 8.9 pin                 |
| current GA | `1.x.y-8.10`          | `-8.10`                | the adapter's 8.10 pin                |
| preview    | `1.x.y-8.11-SNAPSHOT` | `-8.11-SNAPSHOT`       | the adapter's 8.11 pin, a pre-release |

The preview row is snapshot only. A preview line is never released, also not in a release train.
It only gets its snapshot, `<version>-<line>-SNAPSHOT` like every line, until Camunda releases
that minor and the line becomes a GA line. See [decision 45](./DECISIONS.md).

8.11 is the preview line. The nightly matrix builds and tests it, and the checks of a pull request
leave it out. A bug of an alpha cluster belongs into an issue and not in front of a pull request.
8.10 was the preview line until Camunda released `8.10.0` on 2026-09-29. Two bugfix lines instead
of one is the adapter's call, and its README says why under "How long a line lives".

This repository names no Camunda client version. A line takes the client of the Camunda 8 adapter
it builds against. The adapter's published POM names the client it pins for that line
(`camunda8.version.line-<id>` in `vanillabp/camunda8-adapter`), and the
client reaches this build and every application through that POM. So when the adapter raises a pin,
the next build here follows. Nobody edits a number here, and no pull request is needed for it. See
[decision 32](./DECISIONS.md).

The cluster comes from the same pin. The integration tests start the image that
`camunda8-adapter-test-support` names: the adapter filters its pin into
`camunda8-cluster.properties` while building that artifact, and `ClusterUnderTest` reads the image
from there. So client and cluster are one number, and they can only differ when something in this
build manages `io.camunda:camunda-client-java` again. Nothing here may.

Two checks hold that. `Camunda8AdapterOfThisLineTest` in `core` runs in every build. It stops a
build whose adapter was built for another line, and it stops a build whose client is not the
adapter's. The nightly matrix also prints the image of each line beside the client Maven really
resolved, and the line is red while the two differ. A client older than its cluster breaks nothing
a test sees. The literals the newer cluster gained arrive as `UNKNOWN_ENUM_VALUE`, and a fallback
nobody chose reads like one somebody did. That is why the check exists.

A client downgrade inside a line is not supported. Camunda adds enum literals and interface
methods in patch releases and does not count that as breaking, so a build compiled against
`8.9.21` can call a method `8.9.11` never had. Going back therefore fails at runtime and nowhere
near the downgrade. Move the pin forward instead, or move to the line whose pin you want.

A new client is still read rather than trusted, here as well as in the adapter. The adapter's pull
request which raises a pin gets a comment naming the enum literals and the interface methods the new
client added. That comment is written with the adapter's code in mind. So this repository keeps
`camunda8-client-read.properties`, which names the client each line was last read against. Nothing
in the build reads it. Every morning `client-api-changes.yaml` holds it against the adapter's pins.
When a pin moved, the workflow opens one pull request here which raises the record. Its body has
the adapter's report and names the packages here which use a class the report lists. A person
merges it after checking the code, and that merge is the record that the client was read. It never
merges itself. See [decision 33](./DECISIONS.md).

Line 8.10 left nineteen of its thirty integration tests out until 2026-10-01, and it leaves none
out now. The REST gateway of the 8.10 pre-releases threw a `NullPointerException` while it
converted a task listener job whose event carries no user task action, and it dropped the whole
activate-jobs batch with it (`camunda/camunda#58193`). The two events without an action are
`creating` and `canceling`, so the creation of a Camunda-managed user task never finished there.
Eighteen of those tests carried the tag `user-task-listener-jobs`, and the `line-8.10` profile
excluded it. Camunda closed the defect for `8.10.0`. The line was run once without the exclusion to
check that, and the tag went away with the exclusion.

The nineteenth test carried the tag `jobs-handed-out-again`, and that tag went on 2026-10-03. The
reason written here for it was wrong, and the measurement which replaced it says the opposite. The
cluster does hand a job whose lock ran out to a second activation, within a second of the lock. On
`8.10.0` it hands the job back to the worker which already holds it. Camunda fixed the client of
that release, so it keeps asking for jobs while a handler of the same worker runs
(`SUPPORT-34723`). So the test lost a race it had written for itself: it activated the job from
outside and waited for a turn the holding worker never gave it. It needs no second participant now.
The worker of this extension is handed its own listener job again. The run whose lock expired
answers after that, and the cluster refuses that answer. That refusal is what
[decision 13](./DECISIONS.md) rests on, and it is unchanged. The test skips itself on 8.8 and on
8.9, where neither the cluster nor the client has a lease.

Which tags a line leaves out is the property `camunda8.line.excluded-test-tags`, which surefire and
failsafe both read. It is a property and not a setting inside a line profile, because a build
without a profile is the current GA line and would otherwise run a test the line itself leaves
out. No line leaves a test out today, and the property stays empty everywhere until one does.

A release carries its line, for example `1.0.0-8.8`, `1.0.0-8.9` and `1.0.0-8.10`. Snapshots carry
the line as well: `<version>-8.8-SNAPSHOT`, `<version>-8.9-SNAPSHOT` and `<version>-8.10-SNAPSHOT`.
A preview line has the snapshot alone, because a release leaves it out.
`<version>` is the number the default `revision` in `pom.xml` starts with, so the snapshot of `main`
always carries the version of the pom. The workflows which build a line read `<version>` from there
too. After a release, `release.yaml` opens a pull request from the branch `release/<version>` which
raises the number to the next patch and keeps the released versions of VanillaBP which the release
was built with. A release of the same version which runs again replaces that branch and reuses the
pull request. A project can try the line it will use before that line is released. A build without a
profile produces the current GA line, `<version>-8.10-SNAPSHOT`. Line `<line>` reads the Camunda 8
adapter of the same line, at the version which the property `camunda8-adapter.version.line-<line>`
in `pom.xml` names. The adapter publishes its releases and its snapshots per line too, so that is a
release `<adapter-version>-<line>` or a snapshot `<adapter-version>-<line>-SNAPSHOT`. The property
names a snapshot while `main` needs a change of the adapter which is not released yet. The step
'raise' of `release.yaml` turns that snapshot into the released version once that version is
released, and the pull request after the release keeps it.

### How the lines are built

Every line is a build variant of this one source tree, not a maintenance branch. A line is a Maven
profile that selects the Camunda 8 adapter, and the adapter brings the client:

```bash
mvn install                                              # current GA line, <version>-8.10-SNAPSHOT
mvn -Pline-8.8 -Drevision=<version>-8.8-SNAPSHOT clean install  # snapshot of the oldest line
mvn -Pline-8.8 -Drevision=1.0.0-8.8 clean install        # release 1.0.0 of the oldest line
mvn -Pline-8.9 -Drevision=1.0.0-8.9 clean install
```

Every line reads the Camunda 8 adapter of its own line, at the version which
`camunda8-adapter.version.line-<line>` names, see [decision 35](./DECISIONS.md). A line built
against the adapter of another line stops in `core`, because it would run that line's client.
[`AGENTS.md`](./AGENTS.md) shows how to build against an adapter you changed yourself.

Switching a line always needs `clean`, and the CI does it that way. Classes compiled against one
Camunda client are binary compatible with no other one. A method the newer model library inherits
from a type the older one does not have at all is called through the owner the compiler saw. So a
stale `target/` fails at runtime with a `NoClassDefFoundError` rather than at compile time.
Building the same line again is fine.

The version is `${revision}`, resolved into the published POMs by `flatten-maven-plugin`, so the
same commit produces every line and a fix exists on every line the moment it is committed.

The same plugin writes the POM an application reads, and that POM has to stand on its own. It is
flattened in the `oss` mode: every version resolved, no parent, no `dependencyManagement`, no
properties, no profiles. A property would be no help in it. An application activates none of our
profiles, so a published POM still naming `${camunda8.version}` reads the default of the file,
which is the current GA line, on every line. That is what every line did until 2026-09-20. Nobody
had looked, because the source POM reads right and a build of a line uses the source POM. The
installed POM of the 8.8 snapshot named `io.camunda:camunda-client-java` with no version at
all and kept its parent, and that parent said `${camunda8.version.line-8.9}`. An application on
the 8.8 line would have been handed the 8.9 client. A build fits the cluster of the client it was
compiled against, so the line promised a cluster and then took it away. No line is
released yet, so no user ever read such a POM. Since then `Camunda8PublishedPomTest` reads the
published POM on every line. Since decision 32 that POM names no client of its own. It names the
adapter of its line, and the test compares that version with the adapter the build used.

The same POM also names the repository, and it names the root of it in every artifact. Maven
would append the module path to that address and to all three `scm` elements, which points at a
page nobody can open. Four `child.*.inherit.append.path` attributes in the parent switch it off.
Where we deploy is left out of the published POM, because it is nothing a consumer can use. Both
are part of what the test reads.

Nothing else of ours reaches an application either, and that is why the parent is dropped rather
than corrected. What this repository pins for its own build is chosen for the newest line, and a
user of the oldest line has no reason to be handed it. See [decision 12](./DECISIONS.md).

Code that cannot be shared goes into a per-line source directory added by `build-helper-maven-plugin`,
`src/main/java-line-<id>` and `src/test/java-line-<id>`. Only two kinds of code belong there: code
that cannot compile against every supported client, and code that uses something only a newer
cluster has.

Three of those exist today. `Camunda8CallHierarchy` says which workflow a job belongs to when its
process was called by another one. The clients of 8.9 and 8.10 find that in the job, and line 8.8
asks the cluster for it. `Camunda8UserTaskSearch` searches the user tasks of a case. The 8.10
client names all processes of the case in one request, and lines 8.8 and 8.9 send one request per
process. What a report says is the same on every line. What it costs is not.
`Camunda8SuspendedInstances` asks an 8.10 cluster about suspended process instances, and the 8.8
and 8.9 variants ask nothing, because those clusters cannot suspend. How long line 8.8 waits for the
cluster's answer is the adapter's `vanillabp.adapters.<adapter-id>.workflow-visibility-timeout`, the same key
the adapter waits out for the same storage. See [decision 7](./DECISIONS.md).

### What an application pins itself

The published POMs carry no `dependencyManagement`, so what this repository pins for its own
build reaches nobody. An application resolves each dependency from its own platform BOM, or from
the Camunda client when nothing of its own manages it. There are two cases where that may not
be enough.

Protobuf refuses a runtime older than the generated code linked against it, and the Camunda
client brings generated code. A newer runtime is fine. These are the numbers involved, read on
2026-11-13 from the clients of each line and from the two platform BOMs this repository builds
against. The two platform columns were read again, for Spring Boot 4.2.1 on
2026-12-22 and for Quarkus 4.0.2.1 on 2026-12-25:

| Line | Client pin | Its gencode | Its POM names | Spring Boot 4.2.1 manages | Quarkus 4.0.2.1 manages |
|------|------------|-------------|---------------|---------------------------|-------------------------|
| 8.8  | `8.8.46`   | `4.31.1`    | `4.31.1`      | `4.36.2`                  | `4.35.1`                |
| 8.9  | `8.9.28`   | `4.33.6`    | `4.33.6`      | `4.36.2`                  | `4.35.1`                |
| 8.10 | `8.10.9`   | `4.34.2`    | `4.36.2`      | `4.36.2`                  | `4.35.1`                |

The gencode and the version a client's POM names are not always the same. From `8.10.0-rc3` on
the 8.10 client names 4.36.2, while its generated classes check for 4.34.2. Before that, up to
`8.10.0-rc1`, they carried 4.36.2, and an application on line 8.10 had to pin protobuf.

An imported BOM beats a transitive version, so the application runs what its platform manages.
Today that is at least the gencode on every line, so no line needs a pin. Spring Boot 4.0 manages
no protobuf, and the client brings its own. An application pins `protobuf-java` itself when it
gets an older one from somewhere else, such as another BOM or a library, or when a future client
raises its gencode past what the platform manages. It pins it in its own `dependencyManagement`,
above the platform BOM, to the version its client's POM names, which is never older than the
gencode. Nothing published here can do it for the application: its own BOM wins over anything
arriving through us. The VanillaBP Camunda 8 adapter asks protobuf while it builds its client, so a
runtime which is too old stops the boot there, with a message naming both versions and the entry
to add. Read the version a client's POM names rather than guess it:

```bash
mvn -Pline-8.10 -pl spring-boot dependency:tree -Dverbose -Dincludes=com.google.protobuf
```

Where a BOM manages protobuf, only `-Dverbose` shows the version the client asked for, as
"version managed from". Without it the tree names the managed version alone.

This repository's own build has the same pin, `protobuf.version` in `pom.xml`, for every line. It
follows the client of the newest line, and that client arrives through the adapter without a commit
here. So every line of `line-matrix.yaml` reads the tree it resolved and goes red when a dependency
asks for a newer protobuf than the pin. The message names both versions and the property to raise.
See [decision 12](./DECISIONS.md).

The second case is Apache HttpClient 5 on Spring Boot 4.0. The Camunda client talks REST through
it. Spring Boot 4.0 manages `httpclient5` 5.5, and the clients of line 8.9 call a method which came
with 5.6. An application on Spring Boot 4.0 and line 8.9 pins `httpclient5` and `httpcore5` itself,
in its own `dependencyManagement` and above the Spring Boot BOM. Without the pin the VanillaBP
Camunda 8 adapter stops the boot while it builds its client, and the message names the entries to
add. The lines 8.8 and 8.10 run on 5.5. Spring Boot 4.2, which this repository builds against,
manages 5.6, and so did Spring Boot 4.1. So neither this build nor those lines need anything. The numbers and how they were
measured are in the section
[Apache HttpClient 5](https://github.com/vanillabp/camunda8-adapter#apache-httpclient-5)
of the adapter's README.

### What proves a line

Every line is built and tested by `line-matrix.yaml`, which reads the live lines out of the `line-*`
profiles, so the matrix cannot fall behind the build. It runs once a night, and it runs on every
pull request. The lines build beside each other, so a pull request waits for the slowest line and
not for the sum of them.

A pull request used to build the current GA line alone and leave the rest to the night. That was
right while every story had a pull request of its own. Stories arrive as a wave in one pull request
now, so the matrix runs once per wave. A line which breaks is read by whoever wrote the change, not
by whoever opens the repository the next morning.

A line of this repository needs the adapter of the same line underneath it. The VanillaBP Camunda 8
adapter publishes its releases and its snapshots per line, and each of the three
`camunda8-adapter.version.line-*` properties points at one of them, a release or a snapshot. So the
matrix resolves the adapter of each line from the registry. It used to check the adapter out and
compile it once per line, while the adapter published the GA line alone.

The cluster a line meets is the adapter's word rather than ours. Its `test-support` artifact carries
the image and the secondary storage of its line, and the tests here start what that artifact names.
That is why line 8.8 runs with an Elasticsearch beside the cluster and the newer lines do not. The
last step of a line reads that image back and compares it with the client Maven resolved for the
same line. Both come from the adapter's pin, so they only differ when something here manages the
client, and then the line turns red instead of the difference staying invisible.

What no cluster can answer is whether the lines offer the same thing. `bin/api-identity.sh` builds
every line and compares the public API of every JAR with `javap`, and the job `api-identity` runs it
on every pull request. A line may differ in what it does, never in what it offers. A user must never
read the version suffix to find out which methods exist.

An old line therefore holds up a release and not a pull request, and two rules pay for that. A
release runs only when every current GA line was green in the full matrix on its commit. `release.yaml`
runs no tests. Its first job asks GitHub for a green run of `line-matrix.yaml` on that commit, and
nothing is built without it. The commit can be on a hotfix branch. Nothing tests such a branch by
itself, so start the matrix there first, with `gh workflow run line-matrix.yaml --ref <branch>`. It
publishes nothing. A release waits for every GA line. The preview line is never released, so a red
one leaves the run green and gets an issue. `bin/release-lines.sh` says which lines a release publishes,
and no input of the release puts a preview line back. See decisions [44 and 45](./DECISIONS.md).
And a line which breaks in the night opens a GitHub issue.
`release-lines-issue.yaml` writes it with the label `release-lines`, and it names the line, the
commit and what the log said. A line which is still red the next night gets a comment on that issue
rather than a second issue. See [decision 9](./DECISIONS.md). What the log said is Maven's summary
when Maven broke, and otherwise the last lines of the step which broke first. The Camunda 8
adapter's `bin/job-log-excerpt.sh` reads it, see [decision 34](./DECISIONS.md).

### Version ordering, and why Renovate does not use maven versioning

Maven orders the suffix as an addition rather than as a pre-release, and that is what makes the
suffix usable at all: `1.0.0-8.8 > 1.0.0`, and `1.0.0-8.9 < 1.0.0-8.10` numerically rather than
lexically. One comparison goes wrong, and it is the whole risk of a suffix: `1.0.0-8.9 < 1.1.0-8.8`, so "the
newest version" can cross a line boundary. Renovate reads the suffix as a compatibility value
instead of a version part, which fixes exactly that. Extend the preset shipped here to inherit it
in your own application:

```json
{
  "extends": ["github>vanillabp/business-cockpit-camunda8-adapter//renovate/camunda8-lines.json"]
}
```

A preview line is never released, so it has no pre-release versions. Its snapshot is named like
the snapshot of every other line, for example `1.0.1-8.11-SNAPSHOT`, without `alpha`. Which
pre-release of Camunda is inside is the adapter's pin for that line.

## Building

```bash
mvn install
```

That runs everything, the integration tests included. Those start a Camunda 8 cluster and an
Elasticsearch beside it through Testcontainers, so a build needs Docker and takes a few minutes.
Without Docker the integration tests skip themselves and the unit tests still run.

Leaving the integration tests out takes `-DskipITs`. `-DskipTests` on its own skips the unit
tests and still starts the integration tests, because Failsafe 3.6.0 no longer reads that property.

The build reads the snapshots of the platform, of the cockpit and of the Camunda 8 adapter from the
snapshot repository of Maven Central, `https://central.sonatype.com/repository/maven-snapshots/`.
The parent `io.vanillabp:release-parent` names that repository, and reading it needs no login.

Snapshots of this repository go to the snapshot repository of Maven Central through the pipeline
described below, and releases go to Maven Central under the groupId `io.vanillabp.businesscockpit`,
like the rest of the Business Cockpit.

## Test coverage

`mvn install` writes one aggregated JaCoCo report per platform:

1. Spring Boot, over `core` and `spring-boot`, into `test-coverage-report/spring-boot/report`
2. Quarkus, over `core`, `quarkus/runtime` and `quarkus/deployment`, into
   `test-coverage-report/quarkus/report`

Coverage is measured separately per platform, because the tests of one platform never run the
other platform's code. The core is in both reports, and a core class one platform never reaches
names a feature that platform never runs. Click a badge at the top of this page to open the
published report.

The last module of the reactor is `test-coverage-report/coverage-gate`. It reads both reports and
breaks the build when a platform is below its threshold in the root POM
(`coverage.threshold.spring-boot`, `coverage.threshold.quarkus`, in percent of covered
instructions, which is the number the badges show). Both hold 85, the number every VanillaBP
repository stops at, and that is not the target: the rule is `coverage.rule` in the same POM, 90
per platform, so a report between 85 and 90 passes the build and still names a gap. The gate is
where a gap has grown too big to carry, which is why it is never edited to make a build pass. It
also compares every module producing a `jacoco.exec` with the two aggregates, so a module added to
the build without being added to a report cannot stay unnoticed. `CoverageGateTest` is where all
of that happens.

The gate reports what it measured on every run, green ones included, so it is the one test class
of this repository which prints while it passes. The angle brackets stand for the numbers of the
run:

```
coverage gate | Spring Boot: <percent> % instructions (<missed> of <total> missed) | at the rule of 90 %
coverage gate | Quarkus: <percent> % instructions (<missed> of <total> missed) | <gap> points below the rule of 90 %, build breaks below 85 %
```

The reports are written in the `verify` phase and the gate reads them in `test`, so a run which
stops at `package` never gets that far. `mvn package` checks no threshold at all: the gate then
prints a line per platform saying that the coverage was not checked, and those two tests are
reported as skipped, instead of failing over a file the run could not have written.

`TestClassConventionsTest` sits in the same module. It keeps every test class on the output
suppression the printed lines above depend on, and it reads the main sources of this repository,
the per-release-line sources included, for a guiding message whose sentence fell apart: a run of
spaces between two words, or two words a line continuation glued into one.

## What CI runs

`build.yaml` builds and tests a pull request on the current GA line, with the integration tests
against a cluster of that line's client. It also calls the line matrix, so every line is built
before a wave is merged. It runs in a group per pull request, so an open pull request
never takes the waiting run of another one out. Three checks beside it are about the lines:
`api-identity` proves that every line offers the same API, `renovate-configuration` validates the
Renovate files and runs the gating check, and `line-pins-verified` reads which GA lines of the
matrix built. `pin-change` writes into the log whether a pull request moves a pin. It decides
nothing, and it is there because a client patch which merges itself looks like every other pull
request. `readme-toc-check` runs the shared check of
[maven-release-parent](https://github.com/vanillabp/maven-release-parent). It fails a README with
four or more `##` sections and no table of contents at its top. It does not check the anchors.
`dependency-review.yaml` compares the dependencies of a pull request with those of `main`. It fails
when the pull request brings in a dependency with a known vulnerability of severity high or
critical.
`line-matrix.yaml` builds and tests every line, once a night and once per pull request, and it is
what the section [Release lines](#release-lines) is proven by.
`publish-snapshots.yaml` publishes one snapshot per line, `<version>-<line>-SNAPSHOT`, and only for a
push to `main`. It reads the lines out of the `line-*` profiles, like the matrix. The jobs which
publish skip the tests, because the pull request and the nightly matrix test every line, and they
still compile every line against the adapter of that line. They run one after the other. See
[decision 35](./DECISIONS.md). The
snapshot artifacts share their coordinates, so what the other repositories compile against has to
be what `main` holds. It runs in a group of its own, one publish at a time, and a publish which is
already running is never cancelled, because two runs publishing at the same time would overwrite
each other. `release.yaml` is started by hand, and it runs no tests. It reads the live lines out of the `line-*` profiles,
so it cannot fall behind the build, and it publishes each of them to Maven Central from the same
commit.
It deploys no snapshot, so it can run beside a publish.
`release-lines-issue.yaml` runs after each nightly run of
the matrix and opens or updates the GitHub issue of a line which broke.
`main-build-issue.yaml` does the same for `publish-snapshots.yaml`, the build of `main` after a
push, with the label `main-build`. A red push and a red night within 24 hours share one issue, and
each text says which of the two wrote it.
`client-api-changes.yaml` runs every morning and opens or updates the pull request which asks
whether a new Camunda client needs a change here, see [Release lines](#release-lines).

`publish-snapshots.yaml` also publishes the two coverage reports to GitHub Pages, which is
what the badges at the top of this page link to. Its job `coverage` builds and tests the current
GA line for them before the snapshots go out, and a red test there does not stop the snapshots. The
number is the current GA line and nothing else: that job names no `line-*` profile, and a build
without one is line 8.10. The nightly
matrix builds and tests the other lines, but it writes no report.

## Noteworthy & Contributors

[VanillaBP](https://www.github.com/vanillabp/spi-for-java) was developed by
[Phactum](https://www.phactum.at) with the intention of giving back to the community as it has
benefited the community in the past.

![Phactum](./readme/phactum.png)

## License

Copyright 2026 Phactum Softwareentwicklung GmbH

Licensed under the Apache License, Version 2.0
