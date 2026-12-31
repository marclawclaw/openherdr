# Chat for Claude Code in Herdr desktop

Herdr desktop does not say which Claude Code session runs in a terminal, so OpenHerdr can only show those terminals as
plain text. This Claude Code hook labels each Herdr desktop terminal with its session file
(`openherdr.session.kind` and `openherdr.session.value`), and OpenHerdr then opens it as a chat.

This is for Claude run directly in the terminal. For Claude in a container started by
[apod](https://github.com/fryorcraken/apod), apod sets the labels itself, and this hook is not needed.

Prerequisite: `jq` (`sudo dnf install jq` on Fedora).

On the computer that runs Herdr desktop:

```sh
curl -fsSL https://raw.githubusercontent.com/marclawclaw/openherdr/main/contrib/claude-hook/install.sh | sh
```

Then restart Claude in each Herdr terminal. The installer can be run again safely. It keeps your first
`settings.json` as `settings.json.before-openherdr`. From a checkout, `sh install.sh` installs the copy you have.

The hook runs when a Claude session starts, is cleared, resumes or ends. It does nothing outside Herdr desktop, and
ignores `claude -p`. It runs only `herdr-core label` and sends nothing over the network.

To remove it, delete the two `openherdr-session.sh` entries from `~/.claude/settings.json`, and the script from
`~/.claude/hooks/`.

`sh test.sh` checks the hook and the installer in a temporary directory.
