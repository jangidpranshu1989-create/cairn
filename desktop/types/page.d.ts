// Page-side helper functions (dom.js, shopping.js) are serialised into arbitrary web pages and query elements by
// selector, so TypeScript can only see `Element`. They read the HTMLElement fields below defensively at runtime.
interface Element {
  innerText: string;
  style: CSSStyleDeclaration;
  content?: string;
  value?: any;
  disabled?: boolean;
  checked?: boolean;
  focus?(): void;
}
