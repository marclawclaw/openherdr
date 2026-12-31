# Chat with an agent

A person opens an agent and sees its conversation as a chat, not as a terminal. They send it a prompt, watch it work,
and answer when it asks for permission or a choice. If they are elsewhere, a notification says that it needs them.

## Sub-features

- `chat-read` shows prompts, replies and tool calls from the agent's session file.
- `chat-send` sends a prompt and keeps the draft until the server took it.
- `chat-permission` answers a permission prompt with **Enter** or **Deny**.
- `chat-question` answers a question by tapping an option.
- `chat-code` copies a code block of a reply.
- `chat-alert` notifies when an agent needs input or finishes.

## How to get to it (user POV)

- Tap the agent's card on the board, under its tab or under **Needs you**.
- Tap the notification of an agent that needs input. Not reachable here, see Gotchas.
- From the terminal view of the agent, tap **Chat**.

## Driving it with drive

Preconditions:

- The board from the baseline is on screen.

- **Read.** `drive tap claude`. The chat shows "Is the login page ready?" and "Yes. The login page is ready for review."
- **Send.** `drive tap "Message the agent"`, `drive type "Add a test"`, `drive tap Send`. The prompt appears in the chat,
  and after about four seconds "Finished: Add a test" appears and the field is empty.
- **Permission, allowed.** Send "Please approve the change". `drive wait "Waiting for your answer"`. The banner quotes the
  command. `drive tap Enter`. "Created approved.txt." appears, and `drive sh "ls demo"` lists `approved.txt`.
- **Permission, denied.** Send the same prompt after `drive sh "rm demo/approved.txt"`, then `drive tap Deny`. "I did not
  run the command." appears, and `drive sh "ls demo"` does not list the file.
- **Question.** Send "Let me choose a colour", then `drive reveal Green` and `drive tap Green`. The card turns to "Answered"
  and "The button is now green." appears.
- **Copy code.** Send "Show me the build code". Three code blocks appear, each with a copy symbol at its top right.
  `drive tap "Copy code" --nth 1`. The symbol turns to a tick, "Copied" to a screen reader, for two seconds. Tap the
  message field and paste with `adb shell input keyevent 279`: it holds `git status`.
- **Alert.** Send "Please approve the change", then `drive key home`. `drive notifications` lists "claude needs your
  input". Run `drive open` to go back, and answer the prompt.
- **Proof.** A video from the tap on the card to the reply, a shot of each end state, and the file check above.
  `drive herdr agent list` shows the status herdr itself reports.

## Gotchas

- While the agent waits, the board shows `claude` twice. Use `drive tap claude --nth 0`.
- Wait for the text of the reply, not for "Waiting for your answer" alone: the banner of the last prompt can still be
  there. The stand-in takes a prompt sent while a question is open as its answer.
- The alert stays listed after the prompt is answered. Look for it before and after, not after alone.
- The stand-in reads the words "approve", "choose" and "code" in a prompt. Any other prompt gets a plain reply.
- Without KVM the tick of a copied block is gone before `drive screen` or `drive shot` can see it. Look for it in the video.
- The chat follows the session file, not the screen of the terminal. A change to the terminal view needs
  [its own recipe](./terminal.md).
- herdr reads Claude's state from its screen, so a new herdr version can report another state for the stand-in.
  `drive herdr agent explain w1:p1` prints the rule that matched.
- The emulator's `aosp_atd` image has no notification shade, so a tap on a notification cannot be driven there.
