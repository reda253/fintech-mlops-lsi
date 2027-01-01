import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { CopilotResponse } from './CopilotResponse';

describe('CopilotResponse', () => {
  it('affiche gras et code sans interpréter le HTML', () => {
    const { container } = render(<CopilotResponse answer={'**Risque** : `GET /risk`\n<script>alert(1)</script>'} sources={[]} />);
    expect(screen.getByText('Risque').tagName).toBe('STRONG');
    expect(screen.getByText('GET /risk').tagName).toBe('CODE');
    expect(container.querySelector('script')).toBeNull();
    expect(screen.getByText('Aucune source retournée par le service.')).toBeInTheDocument();
  });
  it('affiche les références et documents disponibles', () => {
    render(<CopilotResponse answer="Réponse" sources={[{ reference: 'Source 1', document: 'guide.pdf' }]} />);
    expect(screen.getByText(/Source 1/)).toHaveTextContent('guide.pdf');
  });
});
