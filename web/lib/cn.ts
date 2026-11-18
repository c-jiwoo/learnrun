/** 조건부 className을 합친다. falsy 값은 빠진다. */
export function cn(...classes: Array<string | false | null | undefined>) {
  return classes.filter(Boolean).join(" ");
}
