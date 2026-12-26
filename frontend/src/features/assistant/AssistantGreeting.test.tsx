import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AssistantPanel } from './AssistantPanel';

vi.mock('@/lib/config', () => ({ config: { useMocks: false } }));

describe('accueil local du Copilot', () => {
  afterEach(() => vi.restoreAllMocks());
  it('salue sans appeler le service IA', () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch');
    render(<AssistantPanel onClose={() => {}} />);
    fireEvent.change(screen.getByLabelText('Poser une question'), { target: { value: 'Salut !' } });
    fireEvent.click(screen.getByRole('button', { name: 'Envoyer' }));
    expect(screen.getByText(/Bonjour ! Comment puis-je/)).toBeInTheDocument();
    expect(screen.getByText(/accueil local/)).toBeInTheDocument();
    expect(fetchSpy).not.toHaveBeenCalled();
    expect(screen.getByLabelText('Poser une question')).toHaveValue('');
    expect(screen.getByText('Salut !')).toBeInTheDocument();
  });
  it.each(['que tu fait', 'Que fais-tu ?', 'À quoi tu sers ?', 'Qui es-tu ?'])('explique son rôle localement pour « %s »', (question) => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch');
    render(<AssistantPanel onClose={() => {}} />);
    fireEvent.change(screen.getByLabelText('Poser une question'), { target: { value: question } });
    fireEvent.click(screen.getByRole('button', { name: 'Envoyer' }));
    expect(screen.getByText(/Je suis le Copilot FinTech/)).toHaveTextContent('ne consulte pas automatiquement les transactions en direct');
    expect(screen.getByText(/Présentation locale/)).toBeInTheDocument();
    expect(fetchSpy).not.toHaveBeenCalled();
  });
  it('ne confond pas le rôle du service Risk avec celui du Copilot', () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockImplementation(() => new Promise(() => {}));
    render(<AssistantPanel onClose={() => {}} />);
    fireEvent.change(screen.getByLabelText('Poser une question'), { target: { value: 'Que fait le service Risk ?' } });
    fireEvent.click(screen.getByRole('button', { name: 'Envoyer' }));
    expect(fetchSpy).toHaveBeenCalledWith('/copilot/chat/rag', expect.objectContaining({ method: 'POST' }));
  });
  it('envoie les questions ordinaires au service Copilot', () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockImplementation(() => new Promise(() => {}));
    render(<AssistantPanel onClose={() => {}} />);
    fireEvent.change(screen.getByLabelText('Poser une question'), { target: { value: 'Bonjour, quel est le role de Risk ?' } });
    fireEvent.click(screen.getByRole('button', { name: 'Envoyer' }));
    expect(fetchSpy).toHaveBeenCalledWith('/copilot/chat/rag', expect.objectContaining({ method: 'POST' }));
  });
  it('conserve les échanges et vide le champ à chaque envoi', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({ answer: 'Réponse Risk', sources: [{ reference: 'Source 1', document: 'guide.md' }] }), { status: 200, headers: { 'Content-Type': 'application/json' } }));
    render(<AssistantPanel onClose={() => {}} />);
    const input = screen.getByLabelText('Poser une question');
    fireEvent.change(input, { target: { value: 'Salut' } });
    fireEvent.click(screen.getByRole('button', { name: 'Envoyer' }));
    fireEvent.change(input, { target: { value: 'Que fait Risk ?' } });
    fireEvent.click(screen.getByRole('button', { name: 'Envoyer' }));
    expect(input).toHaveValue('');
    expect(await screen.findByText('Réponse Risk')).toBeInTheDocument();
    expect(screen.getByText('Salut')).toBeInTheDocument();
    expect(screen.getByText('Que fait Risk ?')).toBeInTheDocument();
    expect(screen.getByText(/Source 1/)).toHaveTextContent('guide.md');
    await waitFor(() => expect(input).toBeEnabled());
  });

});
