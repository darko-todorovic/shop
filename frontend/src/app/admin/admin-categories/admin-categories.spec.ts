import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import Keycloak from 'keycloak-js';
import { routerProviders } from '../../app.config';

const CATEGORIES = 'http://localhost:8080/api/categories';

describe('AdminCategories', () => {
  let httpTesting: HttpTestingController;
  let harness: RouterTestingHarness;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        routerProviders,
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: Keycloak, useValue: { authenticated: true, realmAccess: { roles: ['admin'] } } },
      ],
    });
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    httpTesting.verify();
  });

  it('adds a category, empties the box and loads the list again', async () => {
    await openPage();
    const box = harness.routeNativeElement!.querySelector<HTMLInputElement>('input[matInput]')!;
    box.value = ' Toys ';
    box.dispatchEvent(new Event('input'));

    button('Add').click();
    const request = httpTesting.expectOne({ method: 'POST', url: CATEGORIES });
    expect(request.request.body).toEqual({ name: 'Toys' });
    request.flush({ id: 6, name: 'Toys' }, { status: 201, statusText: 'Created' });

    await vi.waitFor(() => httpTesting.expectOne({ method: 'GET', url: CATEGORIES }));
    expect(box.value).toBe('');
  });

  it('does not add a category without a name', async () => {
    await openPage();

    button('Add').click();
    await harness.fixture.whenStable();

    expect(harness.routeNativeElement!.textContent).toContain('Enter a name');
    httpTesting.expectNone({ method: 'POST', url: CATEGORIES });
  });

  it('renames a category with the name the admin types', async () => {
    await openPage();
    vi.spyOn(window, 'prompt').mockReturnValue('Board games');

    button('Rename Games').click();

    expect(httpTesting.expectOne({ method: 'PUT', url: `${CATEGORIES}/3` }).request.body).toEqual({
      name: 'Board games',
    });
  });

  it("tells the admin why catalog refused a delete", async () => {
    await openPage();
    vi.spyOn(window, 'confirm').mockReturnValue(true);

    button('Delete Games').click();
    httpTesting
      .expectOne({ method: 'DELETE', url: `${CATEGORIES}/3` })
      .flush({ detail: 'Category 3 still has products' }, { status: 409, statusText: 'Conflict' });

    await vi.waitFor(() => expect(document.body.textContent).toContain('Category 3 still has products'));
  });

  async function openPage(): Promise<void> {
    harness = await RouterTestingHarness.create('/admin/categories');
    TestBed.tick();
    httpTesting.expectOne(CATEGORIES).flush([
      { id: 1, name: 'Books' },
      { id: 3, name: 'Games' },
    ]);
    await harness.fixture.whenStable();
  }

  function button(label: string): HTMLButtonElement {
    const buttons = [...harness.routeNativeElement!.querySelectorAll('button')];
    return (
      buttons.find((b) => b.getAttribute('aria-label') === label) ??
      buttons.find((b) => b.textContent?.trim() === label)!
    );
  }
});
