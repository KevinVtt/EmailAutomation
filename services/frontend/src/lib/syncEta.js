// Tiempo restante legible a partir de minutos (null = todavía no hay datos para estimar).
export function formatEta(minutes) {
  if (minutes == null) return null;
  if (minutes < 1) return 'menos de 1 min';
  if (minutes < 60) return `~${minutes} min`;
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return m ? `~${h} h ${m} min` : `~${h} h`;
}

// Para syncs cortos (incremental): milisegundos restantes estimados.
export function formatEtaSeconds(ms) {
  if (ms == null || ms < 1000) return null;
  const seconds = Math.ceil(ms / 1000);
  return seconds < 60 ? `~${seconds} s` : formatEta(Math.ceil(seconds / 60));
}
