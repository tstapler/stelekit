// Adds to the page what needs a script: this computer's own command instead of one per way of installing, and Copy.
// Without it, every text and command can still be read and copied by hand.

const COPIED_MS = 3_000;

/** `stelekit browser-extension install` writes command.json with the command that works on this computer. */
async function ownCommand() {
  try {
    return (await (await fetch("command.json")).json()).command;
  } catch {
    return null;
  }
}

function showOnly(command) {
  document.getElementById("run-this").textContent = "If that doesn't help, run this in a terminal:";
  const [first, ...others] = document.querySelectorAll(".command");
  for (const other of others) other.remove();
  first.querySelector("h3").remove();
  first.querySelector("code").textContent = command;
  first.dataset.for = "this computer";
}

function addCopy(box) {
  const code = box.querySelector("code");
  const button = document.createElement("button");
  button.type = "button";
  button.textContent = "Copy";
  button.ariaLabel = `Copy the command for ${box.dataset.for}`;
  const result = document.createElement("span");
  result.className = "result";
  result.role = "status";
  let timer;
  button.addEventListener("click", async () => {
    clearTimeout(timer);
    result.textContent = ""; // Or a screen reader would stay silent when the same word comes again.
    try {
      await navigator.clipboard.writeText(code.textContent);
      result.textContent = "Copied";
      timer = setTimeout(() => (result.textContent = ""), COPIED_MS);
    } catch {
      getSelection().selectAllChildren(code);
      const keys = navigator.platform.startsWith("Mac") ? "Cmd+C" : "Ctrl+C";
      result.textContent = `Couldn't copy. Select the command and press ${keys}.`;
    }
  });
  code.after(button);
  box.append(result);
}

const command = await ownCommand();
if (command) showOnly(command);
for (const box of document.querySelectorAll(".command")) addCopy(box);
// The page grew or shrank above the part that the notice asked for.
if (location.hash) document.getElementById(location.hash.slice(1))?.scrollIntoView();
