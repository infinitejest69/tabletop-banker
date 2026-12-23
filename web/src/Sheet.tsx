import type { ComponentChildren } from "preact";
import { useEffect, useRef } from "preact/hooks";

/** A panel over the page. The browser handles focus, Esc and the back gesture. */
export function Sheet(props: { title: string; close: () => void; children: ComponentChildren }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const dialog = ref.current!;
    // Phones from before 2022 may have no native dialog. The style sheet covers the page for them.
    if (typeof dialog.showModal === "function") dialog.showModal();
    else {
      dialog.setAttribute("open", "");
      dialog.className += " plain";
      dialog.focus();
    }
  }, []);
  return (
    <dialog ref={ref} class="sheet" aria-labelledby="sheet-title" tabIndex={-1} onClose={props.close}>
      <div class="sheet-top">
        <h1 id="sheet-title">{props.title}</h1>
        <button type="button" class="small" onClick={props.close}>
          Close
        </button>
      </div>
      {props.children}
    </dialog>
  );
}
