import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { ProfileDetails } from './ProfileDetails';

describe('Profil',()=>{
 it('présente les données disponibles et les limites du compte admin',()=>{
  render(<MemoryRouter><ProfileDetails user={{username:'admin1',displayName:'Administrateur démo',initials:'AD',role:'ADMIN'}} authMode="demo"/></MemoryRouter>);
  expect(screen.getByRole('heading',{name:'Profil'})).toBeInTheDocument();
  expect(screen.getByText('admin1')).toBeInTheDocument();
  expect(screen.getByText('Non fournie par la session')).toBeInTheDocument();
  expect(screen.getByText(/Mode démonstration/)).toBeInTheDocument();
  expect(screen.getByRole('link',{name:/Utilisateurs/})).toHaveAttribute('href','/users');
  expect(screen.queryByRole('link',{name:/Smart Review/})).not.toBeInTheDocument();
 });
 it('propose les liens analyste sans afficher les liens admin',()=>{
  render(<MemoryRouter><ProfileDetails user={{username:'analyste1',displayName:'Analyste',initials:'AN',role:'ANALYSTE'}} authMode="demo"/></MemoryRouter>);
  expect(screen.getByRole('link',{name:/Smart Review/})).toHaveAttribute('href','/reviews');
  expect(screen.queryByRole('link',{name:/Utilisateurs/})).not.toBeInTheDocument();
 });
});
