/** Keep stored API IDs stable while showing readable ranges. */
export function academicYearKey(value: string | undefined): string {
  const raw=(value??"").trim().toUpperCase();
  if (raw==="LEGACY") return "2025-2026";
  const match=/^(\d{4})\s*[-–—]\s*(\d{4}|\d{2})$/.exec(raw);
  if(!match)return raw;
  const start=Number(match[1]), next=start+1;
  const valid=match[2].length===4?Number(match[2])===next:Number(match[2])===next%100;
  return valid?`${start}-${next}`:raw;
}

export function formatAcademicYear(value: string | undefined): string {
  return academicYearKey(value).replace(/^(\d{4})-(\d{4})$/, "$1–$2");
}

export function academicYearToCreate(value: string): string | undefined {
  const key=academicYearKey(value);
  return /^(?:19|20|21)\d{2}-(?:19|20|21)\d{2}$/.test(key)
    && Number(key.slice(5))===Number(key.slice(0,4))+1&&value.trim().toUpperCase()!=="LEGACY"?key:undefined;
}
