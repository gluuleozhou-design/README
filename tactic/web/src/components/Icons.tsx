import type { ReactNode } from 'react';

/** Solid icons for navigation. The outline set used elsewhere has no filled versions. */
const icon = (body: ReactNode) => ({ size = 22 }: { size?: number }) => <svg width={size} height={size} viewBox="0 0 24 24" fill="currentColor" aria-hidden>{body}</svg>;
export const HomeIcon = icon(<path d="M12 2.8 2 11.2h2.9V21h5.2v-6.3h3.8V21h5.2v-9.8H22z" />);
export const PlayIcon = icon(<path d="M5.5 3.6v16.8L20.5 12z" />);
export const PuzzleIcon = icon(<path d="M20.2 11.2H19V7.4c0-1-.8-1.8-1.8-1.8h-3.8V4.3a2.4 2.4 0 0 0-4.8 0v1.3H4.8C3.8 5.6 3 6.4 3 7.4v3.5h1.3a2.6 2.6 0 0 1 0 5.2H3v3.5c0 1 .8 1.8 1.8 1.8h3.5v-1.3a2.6 2.6 0 0 1 5.2 0v1.3h3.7c1 0 1.8-.8 1.8-1.8V16h1.2a2.4 2.4 0 0 0 0-4.8z" />);
export const AnalysisIcon = icon(<><rect x="3" y="12" width="4.6" height="9" rx=".8" /><rect x="9.7" y="7.4" width="4.6" height="13.6" rx=".8" /><rect x="16.4" y="3" width="4.6" height="18" rx=".8" /></>);
export const LearnIcon = icon(<path d="M12 3.6 .8 9.3 12 15l9-4.6v6.4h1.9V9.3zM5 13.2v3.7c0 1.8 3.1 3.3 7 3.3s7-1.5 7-3.3v-3.7l-7 3.6z" />);
export const BookIcon = icon(<path d="M11.2 5.6C9.300 4.400 6.700 3.900 2.500 4v14.300c4.100-.1 6.700.4 8.700 1.700zM12.800 5.600c1.900-1.200 4.500-1.700 8.700-1.600v14.300c-4.100-.1-6.700.4-8.700 1.700z" />);
export const StatsIcon = icon(<path d="M14.700 5.500h7v7h-2.700V10l-5.700 5.700-4-4L4 17l-1.900-1.900 7.200-7.200 4 4 3.800-3.700h-2.400z" />);
/* Gear: Material Icons, Google, Apache 2.0 */
export const GearIcon = icon(<path d="M19.140 12.940c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.030-1.580a.49.49 0 0 0 .12-.61l-1.920-3.320a.488.488 0 0 0-.59-.22l-2.390.96c-.5-.38-1.030-.7-1.620-.94l-.36-2.540a.484.484 0 0 0-.48-.41h-3.840c-.24 0-.43.17-.47.41l-.36 2.540c-.59.24-1.130.57-1.620.94l-2.390-.96c-.22-.08-.47 0-.59.22L2.740 8.870c-.12.21-.08.47.12.61l2.030 1.580c-.05.3-.09.63-.09.94s.02.64.07.94l-2.030 1.580a.49.49 0 0 0-.12.61l1.920 3.320c.12.22.37.29.59.22l2.390-.96c.5.38 1.030.7 1.620.94l.36 2.540c.05.24.24.41.48.41h3.840c.24 0 .44-.17.47-.41l.36-2.540c.59-.24 1.130-.56 1.620-.94l2.390.96c.22.08.47 0 .59-.22l1.920-3.320c.12-.22.07-.47-.12-.61zM12 15.600A3.600 3.600 0 1 1 12 8.400a3.600 3.600 0 0 1 0 7.200z" />);
const sword = <path d="M2.500 2.500h3.400l10.300 10.300 1.900-1.900 1.500 1.500-2.300 2.300 3.400 3.400.9-.2 1 1-2.700 2.700-1-1 .2-.9-3.400-3.400-2.300 2.300-1.500-1.500 1.900-1.900L3.500 5.900z" />;
export const SwordsIcon = icon(<>{sword}<g transform="matrix(-1 0 0 1 24 0)">{sword}</g></>);
