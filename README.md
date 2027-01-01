# secrets-manager-plugin: Load Secrets job entry for PDI

A **Load Secrets** job entry (General category) that reads secrets from **HashiCorp Vault**, **AWS Secrets
Manager** or **Azure Key Vault** and sets them as variables for the rest of the job. Transformations and job entries
then use `${DB_PASSWORD}`, `${API_KEY}` … in any field that accepts variables, so credentials never sit in `.ktr`/
`.kjb` files, repositories or `kettle.properties`. Uses Java's HTTP client and the Jackson library PDI ships; no
cloud SDKs.

## Install

```bash
mvn package
unzip target/secrets-manager-plugin-*.zip -d <pdi>/data-integration/plugins/
```

## Secret stores

| Store | Settings | Reference | Authentication |
|---|---|---|---|
| HashiCorp Vault (KV v2) | address, namespace (Enterprise), mount (default `secret`) | path, e.g. `etl/warehouse` | token, or AppRole role ID + secret ID |
| AWS Secrets Manager | region, optional endpoint (VPC endpoint) | secret ID or ARN | access key + secret key (+ session token), or the standard `AWS_*` environment variables; requests are signed with Signature V4 |
| Azure Key Vault | vault URL, tenant ID, optional authority host | secret name | Microsoft Entra ID application (client ID + secret) |

Each row of the **Secrets to load** table maps a **variable** to a **secret** and an optional **key**: for JSON
secrets (Vault always, AWS usually) the key selects a value (`password`, or `db.password` for nested objects); empty
takes the whole value. A secret read for several keys is fetched once.

**Scope**: `ROOT_JOB` (default) sets the variables on this job and every job above it; `PARENT_JOB` on this job only.
Transformations and jobs started after the entry see them.

**Security**: secret values are never logged (only the variable names), error messages never contain them, and the
entry's own credentials (Vault token/secret ID, AWS secret key/session token, Azure client secret) are stored with
PDI's password encoding — obfuscation, not encryption — so pass them as variables or parameters at run time
(`-param:VAULT_TOKEN=…`), from the environment, or from your scheduler's secret store. If any secret cannot be read
the entry fails and the job takes its failure hop.

## Sample

`samples/load-secrets-then-run.kjb` loads `DB_USER`/`DB_PASSWORD` from Vault and runs `use-credentials.ktr`, which
reports that the password arrived and its length (never the value):

```bash
./kitchen.sh -file=<repo>/samples/load-secrets-then-run.kjb -param:VAULT_ADDR=https://vault:8200 -param:VAULT_TOKEN=…
```

For a local try, `java -cp target/test-classes com.crosswalkdata.di.job.entries.secrets.MockVault 18200` serves token
`dev-token` with secret `kv/etl/warehouse`.

## Tests

`mvn package` checks the AWS signer against the AWS Signature V4 test suite and runs every store against local mock
servers (token, namespace, AppRole, Entra ID sign-in, nested keys, error reporting without secrets).

## Plugin package (.hpk)

CI also builds `secrets-manager-plugin-<version>.hpk`, the package the Helix Plugin Manager installs (`pdi-plugins install`, Tray,
the Helix server). Its manifest is [helix-plugin.json](helix-plugin.json); the build writes the version into it. The
`kettle-lines` job checks that the plugin compiles to the same classes against every Kettle line the manifest names
(9.4, 10.1, 11.1), so one package serves them all. The package is kept with the build artifacts only; it is not
published or signed yet.

<!-- CWDI-608 probe: docs-only change, do not merge -->
