import { beforeEach } from 'vitest';
import '@testing-library/jest-dom';

// Mock scrollIntoView for jsdom
Element.prototype.scrollIntoView = () => {};

// La sesión ahora es por pestaña (sessionStorage): cada test arranca con una pestaña nueva.
beforeEach(() => sessionStorage.clear());
