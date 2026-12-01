package vn.rikkei.cinemabox.customer;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.ConflictException;
import vn.rikkei.cinemabox.common.PageResponse;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;

@Service
@Transactional(readOnly = true)
public class CustomerService {

    private final CustomerRepository customerRepository;

    public CustomerService(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    @Transactional
    public CustomerResponse create(CreateCustomerRequest req) {
        if (customerRepository.existsByEmail(req.email())) {
            throw new ConflictException("Email đã tồn tại: " + req.email());
        }

        Customer customer = new Customer();
        customer.setFullName(req.fullName());
        customer.setEmail(req.email());
        customer.setPhone(req.phone());
        if (req.memberLevel() == null) {
            customer.setMemberLevel("STANDARD");
        } else {
            customer.setMemberLevel(req.memberLevel());
        }
        customer.setCreatedAt(LocalDateTime.now().withNano(0));

        Customer saved = customerRepository.save(customer);
        return CustomerResponse.from(saved);
    }

    public CustomerResponse getById(Long id) {
        Customer customer = customerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khách hàng id=" + id));
        return CustomerResponse.from(customer);
    }

    public PageResponse<CustomerResponse> list(int page, int size, String memberLevel) {
        if ((long) page * size > Integer.MAX_VALUE) {
            long total;
            if (memberLevel == null) {
                total = customerRepository.count();
            } else {
                total = customerRepository.countByMemberLevel(memberLevel);
            }
            int totalPages = (int) Math.ceil((double) total / size);
            return new PageResponse<>(List.of(), page, size, total, totalPages);
        }

        Pageable pageable = PageRequest.of(page, size, Sort.by("id"));

        Page<Customer> customers;
        if (memberLevel == null) {
            customers = customerRepository.findAll(pageable);
        } else {
            customers = customerRepository.findByMemberLevel(memberLevel, pageable);
        }

        return PageResponse.from(customers.map(CustomerResponse::from));
    }
}
