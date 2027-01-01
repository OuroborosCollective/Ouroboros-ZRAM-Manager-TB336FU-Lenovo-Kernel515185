# Serena MCP and language servers

## Status and scope

This repository includes a read-only Serena project configuration for symbolic code navigation. The configuration is static evidence only. It does not prove an MCP handshake, a language-server query, Android/AGP classpath resolution, an Android build, an emulator run, or a TB336FU device result.

Default language servers:

| Source | Server | Boundary |
| --- | --- | --- |
| `core/**/*.java`, `app/**/*.java`, `tests/*.java` | Eclipse JDT LS (`java`) | Symbol success does not prove Android/AGP classpath resolution. |
| `tools/*.py`, `tests/*.py` | Pyright (`python`) | Runs through `uv`/`uvx`. |
| `tools/*.sh` | Bash (`bash`) | POSIX `/system/bin/sh` diagnostics remain advisory. |
| `.github/workflows/*.yml` | YAML (`yaml`) | Schema validation can require network access. |

Gradle Kotlin DSL (`kotlin`) and JSON (`json`) are optional local-only servers. Kotlin LS is pre-alpha and JSON is experimental. There are no C++ sources, so clangd is not enabled. XML and AIDL remain text-only in this configuration.

## Safety boundary

- Keep `read_only: true`, `agent_interface: tools`, the empty `activation_command`, and the exclusions for `execute_shell_command` and `ToolMarkerCanEdit`.
- Start Serena with `--project <absolute-repository-root>`, `--language-backend LSP`, and `--agent-interface tools` at process launch. The backend and interface are fixed at startup. Later activation can leave global REPL settings active.
- Never switch this setup to the REPL interface. REPL code can bypass tool and `read_only` restrictions.
- `read_only` is not a sandbox. Gradle imports and language servers can write caches or build outputs. Use a disposable worktree or container when strong isolation is required.
- Do not run or suggest `swapon`, `swapoff`, `setprop`, `settings put`, `su`, deletion of foreign files, or P5-P7 laboratory changes.
- Use fixed allow-lists, bounded reads, strict validation, and redaction. Do not expose raw bugreports, secrets, serial numbers, MAC or IP addresses, pairing codes, full device fingerprints, logcat, app lists, or swap paths.
- Trust only the exact local project root after reviewing the repository and `.serena/project.yml`. Never use a broad trusted-path wildcard.

## 1. Install the prerequisites

On the machine that will host Serena, install:

- `uv` and Python 3.13 for Serena. The project itself requires Python 3.11 or newer.
- JDK 17 for the Gradle toolchain, Android SDK Platform 36, and Build Tools 35.0.0.
- Node.js and npm for the shell and YAML servers, and for optional JSON support.
- Network access to the required package registries and Serena download hosts, or an explicitly configured offline JDT LS installation.

Install the current Serena package:

```sh
uv tool install -p 3.13 serena-agent
serena init
serena --version
```

If Serena is already installed, use `uv tool upgrade serena-agent` before troubleshooting tool visibility. Do not use the outdated `serena-mcp-server` package name.

Serena's default JDT LS bundle uses its own JRE 21. Upstream JDT LS mode requires both `jdtls_path` and `lombok_path`, plus JDK 21 or newer. The project itself still uses JDK 17.

## 2. Review and trust the exact project

Review `.serena/project.yml` before starting Serena. If the Java-specific settings are required, add only the exact absolute repository root to `trusted_project_path_patterns` in the global `serena_config.yml`:

```yaml
trusted_project_path_patterns:
  - "/absolute/path/to/Ouroboros-ZRAM-Manager-TB336FU-Lenovo-Kernel515185"
```

Do not append `/**` and do not use a broad wildcard. Project trust is a functionality boundary, not a containment boundary or sandbox. Without trust, Serena ignores `activation_command` and `ls_specific_settings`; the activation command here is deliberately empty.

Prepare the checked Gradle wrapper once in the authorized checkout:

```sh
./gradlew --no-daemon --version
```

This can write Gradle caches. It is intentionally not a Serena activation command. Build and test commands remain in [Local development](LOCAL-DEV.md).

## 3. Connect Vibe Code CLI over stdio

Create the user-level file `~/.vibe/config.d/serena-ozm.toml` on the local machine. This file is not part of the repository. Replace both occurrences of the placeholder with the actual absolute repository root, then add:

```toml
[[mcp_servers]]
name = "serena_ozm"
transport = "stdio"
command = "serena"
cwd = "/absolute/path/to/Ouroboros-ZRAM-Manager-TB336FU-Lenovo-Kernel515185"
args = [
  "start-mcp-server",
  "--context", "ide",
  "--project", "/absolute/path/to/Ouroboros-ZRAM-Manager-TB336FU-Lenovo-Kernel515185",
  "--language-backend", "LSP",
  "--agent-interface", "tools",
  "--transport", "stdio",
  "--enable-web-dashboard", "false",
  "--open-web-dashboard", "false",
  "--headless",
]
startup_timeout_sec = 120
tool_timeout_sec = 240
prompt = "Read-only symbolic code navigation for Ouroboros ZRAM Manager"
```

If `serena` is not on `PATH`, replace `command` with its absolute executable path. On Windows, use forward slashes in the TOML paths, for example `C:/Users/name/project`.

Restart Vibe Code and open the checkout:

```sh
vibe --workdir /absolute/path/to/Ouroboros-ZRAM-Manager-TB336FU-Lenovo-Kernel515185
```

The Vibe Code CLI and VS Code extension share this configuration model. Vibe Desktop supports custom MCP servers but does not embed the CLI. Do not assume that Desktop reads this file. A Desktop local session must use its own MCP settings with the same launch arguments and must pass the same verification below. The Android Vibe Work app cannot execute this local stdio setup.

## 4. Verify in evidence order

### A. Project tooling

From the repository root, run:

```sh
serena project health-check
serena project is_ignored_path evidence/report-1.json
serena project is_ignored_path local.properties
```

The health check starts real project tooling and can write logs under `.serena/logs`. It is not a static parse. Both ignore checks should report the paths as ignored. Keep output sanitized.

### B. MCP transport and startup activation

Confirm through the actual client:

1. MCP `initialize` and `tools/list` complete successfully.
2. `/mcp status` shows `serena_ozm` as connected.
3. `/mcp serena_ozm` lists tools including `serena_ozm_find_symbol`, `serena_ozm_get_symbols_overview`, and `serena_ozm_get_diagnostics_for_file`.
4. Shell, REPL, editing, and memory-writing tools are absent. In particular, `serena_ozm_execute_shell_command` and `serena_ozm_serena_repl` must not be callable.
5. The intended repository was activated by the startup `--project` argument. In the single-project `ide` context, `activate_project` and `get_current_config` are intentionally unavailable. Confirm the active root through `initial_instructions` or a sanitized startup log, then prove it with the target symbol queries below. Do not activate another project later.

Some older Serena versions could advertise editing tools while refusing their execution. If any editing, shell, REPL, or memory-writing tool remains advertised, stop using the connection, upgrade Serena, and repeat the handshake and tool listing. A refused call is not the same as an absent tool.

### C. Real LSP queries

Run these calls through the connected client and record the actual sanitized results:

1. `find_symbol` with `name_path_pattern="MemoryFacts"`, `relative_path="core/src/main/java/org/ouroboroscollective/ozm/core/MemoryFacts.java"`, `depth=0`, and `max_matches=1`.
2. `find_symbol` with `name_path_pattern="SampleCodec"`, `relative_path="app/src/main/java/org/ouroboroscollective/ozm/SampleCodec.java"`, `depth=0`, and `max_matches=1`.
3. `get_diagnostics_for_file` on both Java files with `min_severity=2`. Check specifically whether `org.json.JSONObject`, Android framework types, and the cross-module `MemoryFacts` import resolve.
4. `find_symbol` with `name_path_pattern="offline"`, `relative_path="tools/ozm_probe.py"`, and `max_matches=1`.
5. `get_symbols_overview` for `tools/dev-loop.sh` and `.github/workflows/host.yml`. Record the actual shell and YAML capabilities or limitations instead of assuming equivalent support.

With the Vibe alias, the tool names are prefixed, for example `serena_ozm_find_symbol`.

A Java symbol listing proves parsing and indexing only. Android/AGP classpath support requires the diagnostic check and must be reported separately. If diagnostics are unavailable or imports remain unresolved, mark Android classpath verification as not performed or failed.

### D. Optional Kotlin and JSON

Create an untracked `.serena/project.local.yml` only when needed:

```yaml
language_servers: ["java", "python", "bash", "yaml", "json", "kotlin"]
```

Restart Serena with the same startup `--project` and explicit interface flags, then repeat the handshake and a real `.kts` or non-evidence JSON query. The files under `evidence/` remain ignored. Remove `kotlin` if the pre-alpha server prevents reliable startup.

## 5. Record evidence separately

Use this minimal record after real checks:

```text
Repository revision:
Serena version:
Client and transport:
MCP initialize and tools/list result:
Startup project root:
Advertised tool exclusions verified:
LSP servers and symbol results:
Java diagnostics and Android classpath result:
Host, CI, emulator, or device evidence referenced separately:
Checks not performed:
```

Do not paste raw logs, device identifiers, credentials, or evidence files into the record.

## Troubleshooting

- **`serena` not found**: use the absolute executable path in the client configuration.
- **Editing tools remain visible**: stop, upgrade Serena, and repeat `initialize` and `tools/list`.
- **Java dependency downloads fail**: configure upstream JDT LS with both `jdtls_path` and `lombok_path`, plus JDK 21 or newer.
- **Gradle import cannot find the wrapper**: run `./gradlew --no-daemon --version` once, then restart Serena.
- **Android imports remain unresolved**: record the limitation. Pure-Java core success is not Android/AGP evidence. Evaluate Android Studio with Serena's JetBrains backend as a separate configuration and test it independently.
- **Node-based servers fail**: install Node.js and npm, or remove `bash`, `yaml`, and optional `json` from the local server list.
- **Logs contain sensitive data**: stop sharing them, redact before export, and keep `.serena/logs` ignored.

## References

- [Serena installation](https://oraios.github.io/serena/02-usage/010_installation.html)
- [Running Serena and startup options](https://oraios.github.io/serena/02-usage/020_running.html)
- [Project workflow](https://oraios.github.io/serena/02-usage/040_workflow.html)
- [Configuration and trust boundaries](https://oraios.github.io/serena/02-usage/050_configuration.html)
- [Security model](https://oraios.github.io/serena/02-usage/070_security.html)
- [Language support](https://oraios.github.io/serena/01-about/020_programming-languages.html)
- [Vibe Code MCP servers](https://docs.mistral.ai/vibe/code/cli/mcp-servers)
- [Vibe Code configuration files](https://docs.mistral.ai/vibe/code/cli/configuration)
- [CLI, VS Code, Web, and Desktop differences](https://docs.mistral.ai/vibe/code/choose-cli-vscode-web-sessions)
- [Existing project build and test evidence](INTEGRATION.md)
