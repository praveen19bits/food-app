// Lunch Roulette — shared mock data & helpers. No backend: everything here is simulated client state.

const LR = {
  restaurants: [
    {
      id: 'marios',
      name: "Mario's Pizzeria",
      cuisine: 'Italian',
      rating: 4.3,
      hours: '11:00–15:00',
      img: 'https://images.unsplash.com/photo-1565299624946-b28f40a0ca4b?auto=format&fit=crop&w=800&q=80',
      menu: ['Margherita pizza', 'Pasta', 'Garlic bread'],
      votes: 6
    },
    {
      id: 'sakura',
      name: 'Sakura Kitchen',
      cuisine: 'Japanese',
      rating: 4.5,
      hours: '12:00–15:00',
      img: 'https://images.unsplash.com/photo-1579871494447-9811cf80d66c?auto=format&fit=crop&w=800&q=80',
      menu: ['Sushi', 'Ramen', 'Fried rice'],
      votes: 6
    },
    {
      id: 'udupi',
      name: 'Udupi Krishna Bhavan',
      cuisine: 'South Indian',
      rating: 4.4,
      hours: '07:00–22:00',
      img: 'https://images.unsplash.com/photo-1589301760014-d929f3979dbc?auto=format&fit=crop&w=800&q=80',
      menu: ['Masala dosa', 'Idli', 'Meals thali'],
      votes: 2
    },
    {
      id: 'punjabi',
      name: 'Punjabi Tadka',
      cuisine: 'North Indian',
      rating: 4.1,
      hours: '12:00–23:00',
      img: 'https://images.unsplash.com/photo-1585937421612-70a008356fbe?auto=format&fit=crop&w=800&q=80',
      menu: ['Paneer butter masala', 'Dal', 'Roti'],
      votes: 0
    }
  ],

  groups: [
    { id: 'team42', name: 'Team 42', members: 10, status: 'open', closesAt: '12:15', minutesLeft: 70 },
    { id: 'meera', name: "Meera's Lunch Club", members: 200000, status: 'open', closesAt: '13:00', minutesLeft: 142 }
  ],

  starString(rating) {
    const full = Math.floor(rating);
    const half = rating - full >= 0.5;
    let s = '★'.repeat(full);
    if (half) s += '½';
    return s;
  },

  toast(msg, opts = {}) {
    let el = document.getElementById('lr-toast');
    if (!el) {
      el = document.createElement('div');
      el.id = 'lr-toast';
      el.className = 'toast fixed left-1/2 bottom-6 -translate-x-1/2 z-50 bg-black text-white text-sm font-medium px-5 py-3 rounded-full card-shadow flex items-center gap-2';
      document.body.appendChild(el);
    }
    el.innerHTML = (opts.icon || '') + '<span>' + msg + '</span>';
    requestAnimationFrame(() => el.classList.add('show'));
    clearTimeout(el._t);
    el._t = setTimeout(() => el.classList.remove('show'), 2600);
  },

  // Highlights the current page's nav link.
  markActiveNav() {
    const path = location.pathname.split('/').pop() || 'groups.html';
    document.querySelectorAll('[data-nav]').forEach(a => {
      if (a.getAttribute('data-nav') === path) {
        a.classList.add('text-maroon-700', 'bg-maroon-50');
        a.classList.remove('text-stone-600');
      }
    });
  },

  // Simple mm:ss-ish countdown from a fixed number of minutes, purely cosmetic.
  startCountdown(el, minutesLeft) {
    let totalSeconds = Math.max(0, Math.round(minutesLeft * 60));
    function render() {
      const h = Math.floor(totalSeconds / 3600);
      const m = Math.floor((totalSeconds % 3600) / 60);
      const s = totalSeconds % 60;
      el.textContent = (h > 0 ? h + 'h ' : '') + String(m).padStart(2, '0') + 'm ' + String(s).padStart(2, '0') + 's';
    }
    render();
    setInterval(() => {
      if (totalSeconds > 0) totalSeconds--;
      render();
    }, 1000);
  }
};

document.addEventListener('DOMContentLoaded', () => LR.markActiveNav());
