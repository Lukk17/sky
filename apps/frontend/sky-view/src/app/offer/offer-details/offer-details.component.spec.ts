import {NO_ERRORS_SCHEMA} from '@angular/core';
import {TestBed} from '@angular/core/testing';
import {FormsModule} from '@angular/forms';
import {Location} from '@angular/common';
import {ActivatedRoute, Router} from '@angular/router';
import {BehaviorSubject, of} from 'rxjs';
import {OfferDetailsComponent} from './offer-details.component';
import {Offer, OfferService} from '../../services/offer.service';
import {SkyAuthService} from '../../services/sky-auth.service';
import {BookingService} from '../../services/booking.service';

const offerId = '123e4567-e89b-12d3-a456-426614174000';

function publicOffer(): Offer {
  const offer = new Offer('Harbor', 'Sea view', 120.5, 2, 'Split', 'Croatia');
  offer.id = offerId;
  offer.ownerEmail = '';
  return offer;
}

function setup(currentUser: string | null) {
  const getOfferById = jasmine.createSpy('getOfferById').and.returnValue(of(publicOffer()));
  const getOfferOwner = jasmine.createSpy('getOfferOwner').and.returnValue(of('owner@test.local'));
  const offerService = {
    getOfferById,
    getOfferOwner,
    deleteOffer: () => of(undefined),
  } as unknown as OfferService;
  const navigate = jasmine.createSpy('navigate').and.returnValue(Promise.resolve(true));
  const auth = {
    currentUser$: new BehaviorSubject<string | null>(currentUser),
    login: jasmine.createSpy('login'),
  } as unknown as SkyAuthService;
  const bookingService = {getBookedOffers: () => of([])} as unknown as BookingService;

  TestBed.configureTestingModule({
    declarations: [OfferDetailsComponent],
    imports: [FormsModule],
    schemas: [NO_ERRORS_SCHEMA],
    providers: [
      {provide: OfferService, useValue: offerService},
      {provide: SkyAuthService, useValue: auth},
      {provide: BookingService, useValue: bookingService},
      {provide: Location, useValue: {}},
      {provide: Router, useValue: {navigate, url: '/offer-details'}},
      {provide: ActivatedRoute, useValue: {queryParams: of({offerId})}},
    ],
  });

  const fixture = TestBed.createComponent(OfferDetailsComponent);
  fixture.detectChanges();
  return {component: fixture.componentInstance, getOfferOwner, navigate};
}

describe('OfferDetailsComponent owner actions', () => {
  it('loads the owner email from the protected endpoint and uses it for actions and ownership', () => {
    const {component, getOfferOwner, navigate} = setup('owner@test.local');

    expect(getOfferOwner).toHaveBeenCalledOnceWith(offerId);
    expect(component.ownerEmail).toBe('owner@test.local');
    expect(component.isOwner).toBeTrue();

    component.messageOwner();

    expect(navigate).toHaveBeenCalledOnceWith(['/messages'], {queryParams: {with: 'owner@test.local'}});
  });

  it('does not call the protected owner endpoint when logged out and keeps the actions unavailable', () => {
    const {component, getOfferOwner, navigate} = setup(null);

    expect(getOfferOwner).not.toHaveBeenCalled();
    expect(component.ownerEmail).toBeNull();
    expect(component.isOwner).toBeFalse();

    component.messageOwner();

    expect(navigate).not.toHaveBeenCalled();
  });
});
